package com.coco8talk.dawnward.question;

import com.coco8talk.dawnward.AbstractIntegrationTest;
import com.coco8talk.dawnward.question.mapper.QuestionMapper;
import com.coco8talk.dawnward.question.service.QuestionViewCounter;
import com.coco8talk.dawnward.question.service.QuestionViewSyncJob;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.SqlSessionTemplate;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.jdbc.UncategorizedSQLException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.net.SocketTimeoutException;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class QuestionViewSyncJobTest extends AbstractIntegrationTest {

    @Autowired
    private QuestionViewCounter counter;
    @Autowired
    private QuestionViewSyncJob job;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private SqlSessionTemplate sqlSession;
    @Autowired
    private RedissonClient redisson;
    @MockitoSpyBean
    private StringRedisTemplate redis;

    @MockitoSpyBean
    private QuestionMapper questionMapper;

    private final List<Long> questionIds = new ArrayList<>();

    @AfterEach
    void removeFixtures() {
        redis.delete(questionIds.stream().map(this::deltaKey).toList());
        jdbc.batchUpdate("delete from question where id = ?",
            questionIds.stream().map(id -> new Object[]{id}).toList());
    }

    @Test
    void syncAddsPendingViewsToExistingCountsAcrossBatches() {
        for (long id = 79_101; id <= 79_201; id++) {
            insertQuestion(id, false);
            counter.increment(id);
        }
        counter.increment(79_201);
        assertThat(redis.getExpire(deltaKey(79_201))).isEqualTo(-1L);

        job.sync();

        for (long id : questionIds) {
            assertThat(viewNum(id)).as("题目 %s 的浏览量", id).isEqualTo(id == 79_201 ? 12 : 11);
            assertThat(redis.hasKey(deltaKey(id))).isFalse();
        }
    }

    @Test
    void lockWaitTimeoutReturnsPendingViewsForTheNextSync() {
        long id = 79_202;
        insertQuestion(id, false);
        counter.increment(id);
        counter.increment(id);
        var lockTimeout = new UncategorizedSQLException("批量浏览量更新", null,
            new SQLException("Lock wait timeout exceeded", "HY000", 1205));
        doThrow(lockTimeout).doAnswer(invocation -> sqlSession.getMapper(QuestionMapper.class)
            .addViewDeltas(invocation.getArgument(0))).when(questionMapper).addViewDeltas(anyMap());

        job.sync();

        assertThat(viewNum(id)).isEqualTo(10);
        assertThat(redis.opsForValue().get(deltaKey(id))).isEqualTo("2");

        job.sync();

        assertThat(viewNum(id)).isEqualTo(12);
        assertThat(redis.hasKey(deltaKey(id))).isFalse();
    }

    @Test
    void syncClearsPendingViewsWithoutUpdatingSoftDeletedQuestions() {
        long id = 79_203;
        insertQuestion(id, true);
        counter.increment(id);

        job.sync();

        assertThat(viewNum(id)).isEqualTo(10);
        assertThat(redis.hasKey(deltaKey(id))).isFalse();
    }

    @Test
    void connectionAcquisitionTimeoutReturnsViewsEvenWhenItsCauseIsNetworkTimeout() {
        long id = 79_204;
        insertQuestion(id, false);
        counter.increment(id);
        var connectionFailure = new CannotGetJdbcConnectionException("获取连接失败",
            new SQLException("无法建立连接", "08S01", new SocketTimeoutException("connect timed out")));
        doThrow(connectionFailure).doAnswer(invocation -> sqlSession.getMapper(QuestionMapper.class)
            .addViewDeltas(invocation.getArgument(0))).when(questionMapper).addViewDeltas(anyMap());

        job.sync();

        assertThat(viewNum(id)).isEqualTo(10);
        assertThat(redis.opsForValue().get(deltaKey(id))).isEqualTo("1");

        job.sync();

        assertThat(viewNum(id)).isEqualTo(11);
        assertThat(redis.hasKey(deltaKey(id))).isFalse();
    }

    @Test
    void responseTimeoutAfterCommitDoesNotDoubleCount() {
        long id = 79_205;
        insertQuestion(id, false);
        counter.increment(id);
        doAnswer(invocation -> {
            sqlSession.getMapper(QuestionMapper.class).addViewDeltas(invocation.getArgument(0));
            throw new QueryTimeoutException("等待数据库响应超时", new SocketTimeoutException("Read timed out"));
        }).when(questionMapper).addViewDeltas(anyMap());

        job.sync();
        job.sync();

        assertThat(viewNum(id)).isEqualTo(11);
        assertThat(redis.hasKey(deltaKey(id))).isFalse();
    }

    @Test
    void competingSyncSkipsScanWhileNewViewsWaitForTheNextRun() throws Exception {
        long id = 79_206;
        insertQuestion(id, false);
        counter.increment(id);
        var writing = new CountDownLatch(1);
        var releaseWrite = new CountDownLatch(1);
        doAnswer(invocation -> {
            writing.countDown();
            assertThat(releaseWrite.await(10, TimeUnit.SECONDS)).isTrue();
            return sqlSession.getMapper(QuestionMapper.class).addViewDeltas(invocation.getArgument(0));
        }).when(questionMapper).addViewDeltas(anyMap());

        var workers = Executors.newFixedThreadPool(2);
        try {
            var firstSync = workers.submit(job::sync);
            try {
                assertThat(writing.await(5, TimeUnit.SECONDS)).as("首轮同步已准备写库").isTrue();
                counter.increment(id);
                counter.increment(id);
                workers.submit(job::sync).get(5, TimeUnit.SECONDS);
                verify(redis, times(1)).scan(any(ScanOptions.class));
                assertThat(viewNum(id)).isEqualTo(10);
            } finally {
                releaseWrite.countDown();
                firstSync.get(10, TimeUnit.SECONDS);
            }
        } finally {
            workers.shutdownNow();
        }

        assertThat(viewNum(id)).isEqualTo(11);
        assertThat(redis.opsForValue().get(deltaKey(id))).isEqualTo("2");

        job.sync();

        assertThat(viewNum(id)).isEqualTo(13);
        assertThat(redis.hasKey(deltaKey(id))).isFalse();
    }

    @Test
    void competingSyncSkipsScanAfterTheTimedLockExpiresDuringAnActiveRun() throws Exception {
        long id = 79_211;
        insertQuestion(id, false);
        counter.increment(id);
        var writing = new CountDownLatch(1);
        var resume = new CountDownLatch(1);
        var firstBatch = new AtomicBoolean(true);
        doAnswer(invocation -> {
            if (firstBatch.getAndSet(false)) {
                writing.countDown();
                assertThat(resume.await(10, TimeUnit.SECONDS)).isTrue();
            }
            return sqlSession.getMapper(QuestionMapper.class).addViewDeltas(invocation.getArgument(0));
        }).when(questionMapper).addViewDeltas(anyMap());

        var workers = Executors.newFixedThreadPool(2);
        try {
            var active = workers.submit(job::sync);
            try {
                assertThat(writing.await(5, TimeUnit.SECONDS)).isTrue();
                assertThat(redisson.getLock("lock:job:question:view-sync").forceUnlock()).isTrue();
                counter.increment(id);
                workers.submit(job::sync).get(5, TimeUnit.SECONDS);
                verify(redis, times(1)).scan(any(ScanOptions.class));
            } finally {
                resume.countDown();
                active.get(10, TimeUnit.SECONDS);
            }
        } finally {
            workers.shutdownNow();
        }

        assertThat(viewNum(id)).isEqualTo(11);
        job.sync();
        assertThat(viewNum(id)).isEqualTo(12);
    }

    @Test
    void redisIncrementFailureDoesNotEscapeToTheCaller() {
        long id = 79_207;
        insertQuestion(id, false);
        redis.opsForValue().set(deltaKey(id), "not-a-number");

        assertThatCode(() -> counter.increment(id)).doesNotThrowAnyException();
        assertThat(redis.opsForValue().get(deltaKey(id))).isEqualTo("not-a-number");
    }

    @Test
    @SuppressWarnings("unchecked")
    void failedScanStillPersistsViewsAlreadyReadAndDeleted() {
        long id = 79_208;
        insertQuestion(id, false);
        counter.increment(id);
        Cursor<String> cursor = mock(Cursor.class);
        when(cursor.hasNext()).thenReturn(true)
            .thenThrow(new RedisConnectionFailureException("读取下一批增量键时连接中断"));
        when(cursor.next()).thenReturn(deltaKey(id));
        doReturn(cursor).when(redis).scan(any(ScanOptions.class));

        job.sync();

        assertThat(viewNum(id)).isEqualTo(11);
        assertThat(redis.hasKey(deltaKey(id))).isFalse();
    }

    @Test
    @SuppressWarnings("unchecked")
    void unreadableKeyDoesNotPreventOtherViewsFromSyncing() {
        long unreadableId = 79_209;
        long validId = 79_210;
        insertQuestion(unreadableId, false);
        insertQuestion(validId, false);
        redis.opsForList().rightPush(deltaKey(unreadableId), "unexpected-type");
        counter.increment(validId);
        Cursor<String> cursor = mock(Cursor.class);
        when(cursor.hasNext()).thenReturn(true, true, false);
        when(cursor.next()).thenReturn(deltaKey(unreadableId), deltaKey(validId));
        doReturn(cursor).when(redis).scan(any(ScanOptions.class));

        job.sync();

        assertThat(viewNum(unreadableId)).isEqualTo(10);
        assertThat(redis.opsForList().size(deltaKey(unreadableId))).isEqualTo(1L);
        assertThat(viewNum(validId)).isEqualTo(11);
        assertThat(redis.hasKey(deltaKey(validId))).isFalse();
    }

    private void insertQuestion(long id, boolean deleted) {
        questionIds.add(id);
        jdbc.update("insert into question (id, title, create_user_id, view_num, deleted) values (?, ?, ?, ?, ?)",
            id, "浏览量同步测试-" + id, 1L, 10, deleted ? id : 0L);
    }

    private int viewNum(long id) {
        return jdbc.queryForObject("select view_num from question where id = ?", Integer.class, id);
    }

    private String deltaKey(long id) {
        return "dawnward:question:view:delta:" + id;
    }
}
