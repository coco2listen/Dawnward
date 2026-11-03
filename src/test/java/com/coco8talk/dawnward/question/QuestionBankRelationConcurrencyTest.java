package com.coco8talk.dawnward.question;

import com.coco8talk.dawnward.common.exception.BusinessException;
import com.coco8talk.dawnward.question.mapper.QuestionBankMapper;
import com.coco8talk.dawnward.question.mapper.QuestionBankQuestionMapper;
import com.coco8talk.dawnward.question.mapper.QuestionMapper;
import com.coco8talk.dawnward.question.mapper.QuestionReviewMapper;
import com.coco8talk.dawnward.question.model.dto.CreateQbqDTO;
import com.coco8talk.dawnward.question.model.entity.QuestionBank;
import com.coco8talk.dawnward.question.model.entity.QuestionBankQuestion;
import com.coco8talk.dawnward.question.service.QuestionBankQuestionService;
import com.coco8talk.dawnward.user.model.entity.User;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.SqlSessionTemplate;
import org.mockito.invocation.InvocationOnMock;
import org.mockito.stubbing.Answer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.lang.reflect.InvocationTargetException;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;

/**
 * 题库-题目关联的并发保护：添加、移除、删除题库、删除题目之间的交错，不得留下指向已删除题库或题目的关联；
 * 死锁与加锁超时经真实调用链返回 409「操作冲突，请重试」。
 *
 * <p>从 HTTP（或 Service）入口发起请求，用 {@link MockitoSpyBean} 包装 Mapper 并配合
 * {@link CountDownLatch} 让事务停在指定语句处来构造交错顺序，生产代码不加任何测试钩子。
 * 钩子只对指定角色的线程生效（线程名即角色名）；用另一条 JDBC 连接占住行锁来构造阻塞、死锁与加锁超时，
 * 用 root 连接轮询 {@code performance_schema.data_lock_waits} 确认请求确实被行锁阻塞。
 * 每个用例用唯一题库与题目自造数据，结束时断言不存在指向自己题库或题目的孤儿关联。
 */
class QuestionBankRelationConcurrencyTest extends AbstractQuestionBankRelationTest {

    private static final long WAIT_SECONDS = 15;
    private static final String CONFLICT_MESSAGE = "操作冲突，请重试";
    private static final String NONE_VALID = "题目ID列表中没有有效的题目";
    private static final String BANK_NOT_EMPTY = "题库中有题目不允许删除题库";

    @MockitoSpyBean
    QuestionBankQuestionMapper questionBankQuestionMapper;
    @MockitoSpyBean
    QuestionMapper questionMapperSpy;
    @MockitoSpyBean
    QuestionBankMapper questionBankMapperSpy;
    @MockitoSpyBean
    QuestionReviewMapper questionReviewMapper;
    @Autowired
    QuestionBankQuestionService questionBankQuestionService;
    @Autowired
    SqlSessionTemplate sqlSessionTemplate;

    private final ExecutorService pool = Executors.newFixedThreadPool(6);
    private final List<Gate> gates = new ArrayList<>();
    private final List<Connection> helperConnections = new ArrayList<>();
    private final List<Long> touchedBanks = new ArrayList<>();
    private final List<Long> touchedQuestions = new ArrayList<>();

    @AfterEach
    void cleanUp() throws Exception {
        gates.forEach(Gate::release);
        for (Connection connection : helperConnections) {
            try {
                connection.rollback();
            } catch (SQLException ignored) {
                // 连接可能已被服务端终止
            }
            connection.close();
        }
        pool.shutdownNow();
        assertThat(pool.awaitTermination(WAIT_SECONDS, TimeUnit.SECONDS)).as("线程池应及时关闭").isTrue();
        if (!touchedBanks.isEmpty() && !touchedQuestions.isEmpty()) {
            assertThat(orphanRelations(touchedBanks, touchedQuestions)).as("不应存在指向已删除题库或题目的关联").isZero();
        }
    }

    // ========== 批量添加 × 批量移除 ==========

    @Test
    void batchAddAndBatchRemove_interleaved_bothSucceedAndRelationsAreConsistent() throws Exception {
        Fixture f = fixture(4);
        relate(f.bank, f.q(0), f.admin.getId());
        relate(f.bank, f.q(1), f.admin.getId());
        Gate added = pauseAfterFirstRelationInsert("add");

        Future<Outcome> add = run("add", () -> addBatch(f.cookie, f.bank, f.q(2), f.q(3)));
        added.awaitReached();
        Future<Outcome> remove = run("remove", () -> removeBatch(f.cookie, f.bank, f.q(0), f.q(1)));
        awaitDoneOrBlocked(remove);
        added.release();

        assertOk(add.get(WAIT_SECONDS, TimeUnit.SECONDS));
        assertOk(remove.get(WAIT_SECONDS, TimeUnit.SECONDS));
        assertThat(relatedQuestionIds(f.bank)).containsExactly(f.q(2), f.q(3));
    }

    // ========== 重叠添加中一个回滚 ==========

    @Test
    void overlappingBatchAdds_oneHitsDuplicateKey_rollsBackWholeBatchAndOtherCommits() throws Exception {
        Fixture f = fixture(3);
        Gate firstInserted = pauseAfterFirstRelationInsert("add-b");

        // B 先写入 q1 并停住（未提交）；A 写入 q0 后在 q1 上等待 B 的未提交行
        Future<Outcome> addB = run("add-b", () -> addBatch(f.cookie, f.bank, f.q(1), f.q(2)));
        firstInserted.awaitReached();
        Future<Outcome> addA = run("add-a", () -> addBatch(f.cookie, f.bank, f.q(0), f.q(1)));
        awaitLockWaiters(1);
        firstInserted.release();

        assertOk(addB.get(WAIT_SECONDS, TimeUnit.SECONDS));
        assertThat(addA.get(WAIT_SECONDS, TimeUnit.SECONDS)).isEqualTo(new Outcome(400, 400, NONE_VALID));
        assertThat(relatedQuestionIds(f.bank)).as("A 整体回滚，q0 不应留下").containsExactly(f.q(1), f.q(2));
    }

    @Test
    void singleAdd_duplicateInsertedAfterCheck_reportsAlreadyInBank() {
        Fixture f = fixtureWithoutLogin(1);
        doAnswer(invocation -> {
            Object result = real(invocation);
            // 校验之后、写入之前，另一个事务（另一线程、另一连接）提交了同一条关联
            run("other-writer", () -> {
                relate(f.bank, f.q(0), f.admin.getId());
                return null;
            }).get(WAIT_SECONDS, TimeUnit.SECONDS);
            return result;
        }).when(questionBankQuestionMapper).selectOne(any(), anyBoolean());

        CreateQbqDTO dto = new CreateQbqDTO();
        dto.setQuestionId(f.q(0));
        dto.setCreateUserId(f.admin.getId());
        dto.setQuestionBankId(f.bank);

        assertThatThrownBy(() -> questionBankQuestionService.adminCreateQbq(dto))
            .isInstanceOfSatisfying(BusinessException.class, e -> {
                assertThat(e.getCode()).isEqualTo(400);
                assertThat(e.getMessage()).isEqualTo("当前题目已存在于此题库");
            });
        assertThat(relatedQuestionIds(f.bank)).containsExactly(f.q(0));
    }

    // ========== 添加关联 × 删除题库 ==========

    @Test
    void addWhileBankDeletionHoldsRowLock_addWaitsThenReportsBankMissing() throws Exception {
        Fixture f = fixture(1);
        Gate beforeSoftDelete = pauseBeforeBankSoftDelete("delete-bank");

        Future<Outcome> delete = run("delete-bank", () -> deleteBank(f.cookie, f.bank));
        beforeSoftDelete.awaitReached();
        Future<Outcome> add = run("add", () -> addBatch(f.cookie, f.bank, f.q(0)));
        awaitDoneOrBlocked(add);
        beforeSoftDelete.release();

        assertOk(delete.get(WAIT_SECONDS, TimeUnit.SECONDS));
        assertThat(add.get(WAIT_SECONDS, TimeUnit.SECONDS)).isEqualTo(new Outcome(400, 400, "题库不存在"));
        assertThat(bankDeleted(f.bank)).isEqualTo(f.bank);
        assertThat(relationCount(f.bank)).isZero();
    }

    @Test
    void deleteWhileAddHoldsUncommittedRelation_deleteWaitsThenSeesRelation() throws Exception {
        Fixture f = fixture(1);
        Gate inserted = pauseAfterFirstRelationInsert("add");

        Future<Outcome> add = run("add", () -> addBatch(f.cookie, f.bank, f.q(0)));
        inserted.awaitReached();
        Future<Outcome> delete = run("delete-bank", () -> deleteBank(f.cookie, f.bank));
        awaitDoneOrBlocked(delete);
        inserted.release();

        assertOk(add.get(WAIT_SECONDS, TimeUnit.SECONDS));
        assertThat(delete.get(WAIT_SECONDS, TimeUnit.SECONDS)).isEqualTo(new Outcome(400, 400, BANK_NOT_EMPTY));
        assertThat(bankDeleted(f.bank)).isZero();
        assertThat(relatedQuestionIds(f.bank)).containsExactly(f.q(0));
    }

    @Test
    void bankDeletedAfterAddValidation_addReportsBankMissingAndLeavesNoRelation() throws Exception {
        Fixture f = fixture(1);
        Gate validated = pauseAfterQuestionValidation("add");

        Future<Outcome> add = run("add", () -> addBatch(f.cookie, f.bank, f.q(0)));
        validated.awaitReached();
        assertOk(deleteBank(f.cookie, f.bank));
        validated.release();

        assertThat(add.get(WAIT_SECONDS, TimeUnit.SECONDS)).isEqualTo(new Outcome(400, 400, "题库不存在"));
        assertThat(relationCount(f.bank)).isZero();
    }

    @Test
    void deleteSnapshotTakenBeforeAddCommits_deleteStillSeesCommittedRelation() throws Exception {
        Fixture f = fixture(1);
        Gate snapshotTaken = pauseAfterBankRead("delete-bank");

        Future<Outcome> delete = run("delete-bank", () -> deleteBank(f.cookie, f.bank));
        snapshotTaken.awaitReached();
        assertOk(addBatch(f.cookie, f.bank, f.q(0)));
        snapshotTaken.release();

        assertThat(delete.get(WAIT_SECONDS, TimeUnit.SECONDS)).isEqualTo(new Outcome(400, 400, BANK_NOT_EMPTY));
        assertThat(bankDeleted(f.bank)).isZero();
        assertThat(relatedQuestionIds(f.bank)).containsExactly(f.q(0));
    }

    @Test
    void bankSoftDeleteAffectsNoRow_returns500DeleteFailed() throws Exception {
        Fixture f = fixture(1);
        doReturn(0).when(questionBankMapperSpy).deleteById(any(QuestionBank.class));

        assertThat(deleteBank(f.cookie, f.bank)).isEqualTo(new Outcome(500, 500, "删除题库失败"));
        assertThat(bankDeleted(f.bank)).isZero();
    }

    // ========== 添加关联 × 删除题目 ==========

    @Test
    void questionDeletedAfterAddValidation_addSkipsItAndLeavesNoOrphan() throws Exception {
        Fixture f = fixture(2);
        Gate validated = pauseAfterQuestionValidation("add");

        Future<Outcome> add = run("add", () -> addBatch(f.cookie, f.bank, f.q(0), f.q(1)));
        validated.awaitReached();
        assertOk(deleteQuestion(f.cookie, f.q(0)));
        validated.release();

        assertOk(add.get(WAIT_SECONDS, TimeUnit.SECONDS));
        assertThat(relatedQuestionIds(f.bank)).containsExactly(f.q(1));
        assertThat(questionDeleted(f.q(0))).isEqualTo(f.q(0));
    }

    @Test
    void addWhileQuestionDeletionHoldsRowLock_addWaitsThenSkipsDeletedQuestion() throws Exception {
        Fixture f = fixture(2);
        Gate midDeletion = pauseBeforeReviewCleanup("delete-question");

        Future<Outcome> delete = run("delete-question", () -> deleteQuestion(f.cookie, f.q(0)));
        midDeletion.awaitReached();
        Future<Outcome> add = run("add", () -> addBatch(f.cookie, f.bank, f.q(0), f.q(1)));
        awaitDoneOrBlocked(add);
        midDeletion.release();

        assertOk(delete.get(WAIT_SECONDS, TimeUnit.SECONDS));
        assertOk(add.get(WAIT_SECONDS, TimeUnit.SECONDS));
        assertThat(relatedQuestionIds(f.bank)).containsExactly(f.q(1));
    }

    @Test
    void batchDeleteQuestions_removesRelationsAddedBeforeTheyAreDeleted() throws Exception {
        Fixture f = fixture(2);
        relate(f.bank, f.q(0), f.admin.getId());

        assertOk(batchDeleteQuestions(f.cookie, f.q(0), f.q(1)));

        assertThat(relationCount(f.bank)).isZero();
        assertThat(questionDeleted(f.q(0))).isEqualTo(f.q(0));
        assertThat(questionDeleted(f.q(1))).isEqualTo(f.q(1));
    }

    // ========== 死锁与加锁超时 → 409 ==========

    @Test
    void deadlockBetweenAddAndAnotherTransaction_returns409AndRollsBack() throws Exception {
        Fixture f = fixture(1);
        // 另一个事务先修改并锁住题目行（工作量大于添加请求，使添加请求成为死锁牺牲者）
        Connection other = helperConnection();
        try (Statement st = other.createStatement()) {
            st.executeUpdate("update question set view_num = view_num + 1 where id = " + f.q(0));
            for (long scratch : scratchQuestions(f.admin, 5)) {
                st.executeUpdate("update question set view_num = view_num + 1 where id = " + scratch);
            }
        }

        // 添加请求先拿到题库共享锁，再在题目行上等待
        Future<Outcome> add = run("add", () -> addBatch(f.cookie, f.bank, f.q(0)));
        awaitLockWaiters(1);
        // 另一个事务再要题库排他锁，形成环路
        Future<Object> otherLock = run("other", () -> {
            try (Statement st = other.createStatement()) {
                st.executeQuery("select id from question_bank where id = " + f.bank + " for update").close();
            }
            return null;
        });

        assertThat(add.get(WAIT_SECONDS, TimeUnit.SECONDS)).isEqualTo(new Outcome(409, 409, CONFLICT_MESSAGE));
        otherLock.get(WAIT_SECONDS, TimeUnit.SECONDS);
        other.rollback();
        assertThat(relationCount(f.bank)).isZero();
    }

    @Test
    void lockWaitTimeoutOnAdd_returns409AndRollsBack() throws Exception {
        Fixture f = fixture(1);
        Connection other = helperConnection();
        try (Statement st = other.createStatement()) {
            st.executeQuery("select id from question_bank where id = " + f.bank + " for update").close();
        }
        shortenLockWaitTimeoutAfterQuestionValidation("add");

        Future<Outcome> add = run("add", () -> addBatch(f.cookie, f.bank, f.q(0)));

        assertThat(add.get(WAIT_SECONDS, TimeUnit.SECONDS)).isEqualTo(new Outcome(409, 409, CONFLICT_MESSAGE));
        assertThat(relationCount(f.bank)).isZero();
    }

    @Test
    void lockWaitTimeoutOnBankDeletion_returns409AndKeepsBank() throws Exception {
        Fixture f = fixture(0);
        Connection other = helperConnection();
        try (Statement st = other.createStatement()) {
            st.executeQuery("select id from question_bank where id = " + f.bank + " for share").close();
        }
        shortenLockWaitTimeoutAfterBankRead("delete-bank");

        Future<Outcome> delete = run("delete-bank", () -> deleteBank(f.cookie, f.bank));

        assertThat(delete.get(WAIT_SECONDS, TimeUnit.SECONDS)).isEqualTo(new Outcome(409, 409, CONFLICT_MESSAGE));
        assertThat(bankDeleted(f.bank)).isZero();
    }

    // ========== 夹具与交错工具 ==========

    private record Fixture(User admin, Cookie cookie, long bank, List<Long> questions) {
        long q(int index) {
            return questions.get(index);
        }
    }

    /** 题目 ID 按创建顺序递增，批量写入按 ID 升序，因此 q(0) &lt; q(1) &lt; ... */
    private Fixture fixture(int questionCount) throws Exception {
        Fixture f = fixtureWithoutLogin(questionCount);
        return new Fixture(f.admin, login(f.admin), f.bank, f.questions);
    }

    private Fixture fixtureWithoutLogin(int questionCount) {
        User admin = insertAdmin();
        long bank = seedBank(admin);
        List<Long> questions = new ArrayList<>();
        for (int i = 0; i < questionCount; i++) {
            questions.add(seedQuestion(admin));
        }
        touchedBanks.add(bank);
        touchedQuestions.addAll(questions);
        return new Fixture(admin, null, bank, questions);
    }

    private List<Long> scratchQuestions(User admin, int count) {
        List<Long> ids = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            ids.add(seedQuestion(admin));
        }
        return ids;
    }

    /** 让线程在钩子处停住，直到测试放行；同一个门只拦第一次。 */
    private final class Gate {
        private final CountDownLatch reached = new CountDownLatch(1);
        private final CountDownLatch released = new CountDownLatch(1);
        private final AtomicBoolean used = new AtomicBoolean();

        /** 在 Mapper 钩子里调用，不能抛受检异常，否则会被代理包成 UndeclaredThrowableException。 */
        void pauseOnce() {
            if (used.compareAndSet(false, true)) {
                reached.countDown();
                try {
                    if (!released.await(WAIT_SECONDS * 2, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("gate was never released");
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("interrupted while paused", e);
                }
            }
        }

        void awaitReached() throws InterruptedException {
            assertThat(reached.await(WAIT_SECONDS, TimeUnit.SECONDS)).as("线程应到达钩子").isTrue();
        }

        void release() {
            released.countDown();
        }
    }

    private Gate newGate() {
        Gate gate = new Gate();
        gates.add(gate);
        return gate;
    }

    /**
     * 调用被包装的真实 Mapper。Mockito 对 MyBatis Mapper 接口代理无法 {@code callRealMethod}
     * （报 abstract real method），改为从同一个 {@link SqlSessionTemplate} 取一个未被包装的 Mapper 代理，
     * 在其上反射调用同一方法，仍参与当前 Spring 事务。
     */
    private Object real(InvocationOnMock invocation) throws Throwable {
        Object spy = invocation.getMock();
        Class<?> mapperType = spy == questionMapperSpy ? QuestionMapper.class
            : spy == questionBankMapperSpy ? QuestionBankMapper.class
            : spy == questionBankQuestionMapper ? QuestionBankQuestionMapper.class
            : QuestionReviewMapper.class;
        try {
            return invocation.getMethod().invoke(sqlSessionTemplate.getMapper(mapperType), invocation.getArguments());
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }

    private static boolean onRole(String role) {
        return Thread.currentThread().getName().equals(role);
    }

    private <T> Future<T> run(String role, Callable<T> task) {
        return pool.submit(() -> {
            Thread thread = Thread.currentThread();
            String original = thread.getName();
            thread.setName(role);
            try {
                return task.call();
            } finally {
                thread.setName(original);
            }
        });
    }

    /** 该角色写入第一条关联行之后停住（行已插入、事务未提交）。 */
    private Gate pauseAfterFirstRelationInsert(String role) {
        Gate gate = newGate();
        doAnswer(invocation -> {
            Object result = real(invocation);
            if (onRole(role)) {
                gate.pauseOnce();
            }
            return result;
        }).when(questionBankQuestionMapper).insert(any(QuestionBankQuestion.class));
        return gate;
    }

    /** 该角色完成题目有效性普通读校验之后停住（尚未加锁、尚未写入）。 */
    private Gate pauseAfterQuestionValidation(String role) {
        Gate gate = newGate();
        doAnswer(invocation -> {
            Object result = real(invocation);
            if (onRole(role)) {
                gate.pauseOnce();
            }
            return result;
        }).when(questionMapperSpy).selectByIds(any());
        return gate;
    }

    /** 该角色读出题库（普通读，事务快照在此建立）之后停住。 */
    private Gate pauseAfterBankRead(String role) {
        Gate gate = newGate();
        doAnswer(invocation -> {
            Object result = real(invocation);
            if (onRole(role)) {
                gate.pauseOnce();
            }
            return result;
        }).when(questionBankMapperSpy).selectById(any(java.io.Serializable.class));
        return gate;
    }

    /** 该角色软删除题库之前停住（此时已持有题库行锁）。 */
    private Gate pauseBeforeBankSoftDelete(String role) {
        Gate gate = newGate();
        doAnswer(invocation -> {
            if (onRole(role)) {
                gate.pauseOnce();
            }
            return real(invocation);
        }).when(questionBankMapperSpy).deleteById(any(QuestionBank.class));
        return gate;
    }

    /** 该角色删除题目的审核记录之前停住（题目已被锁定并软删除，关联已清理，事务未提交）。 */
    private Gate pauseBeforeReviewCleanup(String role) {
        Gate gate = newGate();
        doAnswer(invocation -> {
            if (onRole(role)) {
                gate.pauseOnce();
            }
            return real(invocation);
        }).when(questionReviewMapper).delete(any());
        return gate;
    }

    private void shortenLockWaitTimeoutAfterQuestionValidation(String role) {
        doAnswer(shortLockWait(role)).when(questionMapperSpy).selectByIds(any());
    }

    private void shortenLockWaitTimeoutAfterBankRead(String role) {
        doAnswer(shortLockWait(role)).when(questionBankMapperSpy).selectById(any(java.io.Serializable.class));
    }

    /** 真实读完成后，把当前事务连接的加锁等待上限改成 2 秒，事务结束后恢复。 */
    private Answer<Object> shortLockWait(String role) {
        return invocation -> {
            Object result = real(invocation);
            if (onRole(role) && TransactionSynchronizationManager.isSynchronizationActive()) {
                jdbcTemplate.execute("SET SESSION innodb_lock_wait_timeout = 2");
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override
                    public void afterCompletion(int status) {
                        jdbcTemplate.execute("SET SESSION innodb_lock_wait_timeout = DEFAULT");
                    }
                });
            }
            return result;
        };
    }

    // ========== 锁等待观测 ==========

    private Connection helperConnection() throws SQLException {
        Connection connection = DriverManager.getConnection(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
        connection.setAutoCommit(false);
        helperConnections.add(connection);
        return connection;
    }

    private int lockWaiters() throws SQLException {
        try (Connection root = DriverManager.getConnection(MYSQL.getJdbcUrl(), "root", MYSQL.getPassword());
             Statement st = root.createStatement();
             ResultSet rs = st.executeQuery(
                 "select count(*) from performance_schema.data_lock_waits")) {
            rs.next();
            return rs.getInt(1);
        }
    }

    private String dumpTransactions() throws SQLException {
        StringBuilder sb = new StringBuilder();
        try (Connection root = DriverManager.getConnection(MYSQL.getJdbcUrl(), "root", MYSQL.getPassword());
             Statement st = root.createStatement();
             ResultSet rs = st.executeQuery(
                 "select trx_id, trx_state, trx_query from information_schema.innodb_trx")) {
            while (rs.next()) {
                sb.append(rs.getString(1)).append(' ').append(rs.getString(2)).append(' ')
                    .append(rs.getString(3)).append('\n');
            }
        }
        try (Connection root = DriverManager.getConnection(MYSQL.getJdbcUrl(), "root", MYSQL.getPassword());
             Statement st = root.createStatement();
             ResultSet rs = st.executeQuery(
                 "select id, command, state, info from information_schema.processlist where db = 'dawnward'")) {
            while (rs.next()) {
                sb.append("PL ").append(rs.getString(1)).append(' ').append(rs.getString(2)).append(' ')
                    .append(rs.getString(3)).append(' ').append(rs.getString(4)).append('\n');
            }
        }
        Thread.getAllStackTraces().forEach((t, frames) -> {
            if (t.getName().equals("add") || t.getName().startsWith("delete")) {
                sb.append(t.getName()).append(' ').append(t.getState()).append('\n');
                for (int i = 0; i < Math.min(frames.length, 25); i++) {
                    sb.append("   ").append(frames[i]).append('\n');
                }
            }
        });
        return sb.toString();
    }

    private void awaitLockWaiters(int expected) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(WAIT_SECONDS);
        while (lockWaiters() < expected) {
            assertThat(System.nanoTime()).as("应有 %s 个事务在等锁\n%s", expected, dumpTransactions()).isLessThan(deadline);
            Thread.sleep(50);
        }
    }

    /** 等到请求已结束，或已被行锁阻塞；两种情况都说明交错已经成立，可以放行被停住的一方。 */
    private void awaitDoneOrBlocked(Future<?> request) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(WAIT_SECONDS);
        while (!request.isDone() && lockWaiters() == 0) {
            assertThat(System.nanoTime()).as("请求应结束或被锁阻塞\n%s", dumpTransactions()).isLessThan(deadline);
            Thread.sleep(50);
        }
    }

    private static void assertOk(Outcome outcome) {
        assertThat(outcome.status()).as(outcome.toString()).isEqualTo(200);
        assertThat(outcome.code()).as(outcome.toString()).isEqualTo(200);
    }
}
