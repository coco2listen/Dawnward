package com.coco8talk.dawnward.question;

import at.favre.lib.crypto.bcrypt.BCrypt;
import com.coco8talk.dawnward.AbstractIntegrationTest;
import com.coco8talk.dawnward.auth.api.UserRoleEnums;
import com.coco8talk.dawnward.question.service.QuestionViewSyncJob;
import com.coco8talk.dawnward.interaction.mapper.UserThumbMapper;
import com.coco8talk.dawnward.question.model.entity.QuestionBank;
import com.coco8talk.dawnward.question.mapper.QuestionBankMapper;
import com.coco8talk.dawnward.question.model.entity.Question;
import com.coco8talk.dawnward.question.mapper.QuestionMapper;
import com.coco8talk.dawnward.common.constant.CommonConstant;
import com.coco8talk.dawnward.user.model.entity.User;
import com.coco8talk.dawnward.user.mapper.UserMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static com.coco8talk.dawnward.RedisTestSupport.spyValueOperations;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 题目删除链路（Issue #17）：批量 / 单题删除与关联清理、提交后失效缓存、中途失败整体回滚且缓存不被提前驱逐。
 *
 * <p>全程走 HTTP，数据库最终状态用 {@link JdbcTemplate} 断言（绕过 {@code @TableLogic} 过滤）。
 * HTTP 状态码与 {@code ApiResponse.code} 一致（ADR 0001），两者都断言。
 */
@AutoConfigureMockMvc
class QuestionDeletionChainTest extends AbstractIntegrationTest {

    private static final String USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";
    private static final String SA_TOKEN_NAME = "dawnward";
    private static final String PASSWORD = "Passw0rd123";
    private static final int APPROVED = 1;

    @Autowired
    MockMvc mockMvc;
    @Autowired
    UserMapper userMapper;
    @MockitoSpyBean
    QuestionMapper questionMapper;
    @Autowired
    QuestionBankMapper questionBankMapper;
    @Autowired
    JdbcTemplate jdbcTemplate;
    @MockitoSpyBean
    StringRedisTemplate redis;
    @Autowired
    QuestionViewSyncJob viewSyncJob;

    @MockitoSpyBean
    UserThumbMapper userThumbMapper;

    private final List<Long> seededQuestionIds = new ArrayList<>();

    @AfterEach
    void evictSeededKeys() {
        for (Long id : seededQuestionIds) {
            redis.delete(List.of("dawnward:cache:question:detail:" + id, fenceKey(id),
                "dawnward:question:view:delta:" + id));
        }
    }

    @Test
    void batchDelete_withAllAssociations_removesRowsAndEvictsCache() throws Exception {
        User admin = insertUser("adm", UserRoleEnums.ADMIN);
        long bankId = insertBank(admin);
        Question q1 = seedQuestion(admin.getId());
        Question q2 = seedQuestion(admin.getId());
        for (Question q : List.of(q1, q2)) {
            seedAssociations(q.getId(), bankId, admin.getId());
            warmDetail(q);
        }

        batchDelete(login(admin), q1.getId(), q2.getId())
            .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));

        for (Question q : List.of(q1, q2)) {
            assertThat(deletedOf(q.getId())).isEqualTo(q.getId());
            assertThat(countByQuestion("question_bank_question", q.getId())).isZero();
            assertThat(countByQuestion("question_review", q.getId())).isZero();
            assertThat(countByQuestion("user_thumb", q.getId())).isZero();
            assertThat(countByQuestion("user_favourite", q.getId())).isZero();
            readDetail(q.getId()).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value(404));
        }
    }

    @Test
    void batchDelete_withoutAnyAssociations_succeeds() throws Exception {
        User admin = insertUser("adm", UserRoleEnums.ADMIN);
        Question q1 = seedQuestion(admin.getId());
        Question q2 = seedQuestion(admin.getId());

        batchDelete(login(admin), q1.getId(), q2.getId())
            .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));

        assertThat(deletedOf(q1.getId())).isEqualTo(q1.getId());
        assertThat(deletedOf(q2.getId())).isEqualTo(q2.getId());
    }

    @Test
    void batchDelete_withOnlyThumbs_succeeds() throws Exception {
        User admin = insertUser("adm", UserRoleEnums.ADMIN);
        Question q = seedQuestion(admin.getId());
        insertThumb(q.getId());

        batchDelete(login(admin), q.getId())
            .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));

        assertThat(deletedOf(q.getId())).isEqualTo(q.getId());
        assertThat(countByQuestion("user_thumb", q.getId())).isZero();
    }

    @Test
    void adminSingleDelete_withoutBankRelation_succeedsAndEvictsCache() throws Exception {
        User admin = insertUser("adm", UserRoleEnums.ADMIN);
        Question q = seedQuestion(admin.getId());
        warmDetail(q);

        mockMvc.perform(delete("/questions/admin").cookie(login(admin)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"id\":\"%d\"}".formatted(q.getId())))
            .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));

        searchQuestion(q.getId()).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.records").isEmpty());
        readDetail(q.getId()).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value(404));
    }

    @Test
    void userSingleDelete_withoutBankRelation_succeedsAndEvictsCache() throws Exception {
        User owner = insertUser("own", UserRoleEnums.NORMAL);
        Question q = seedQuestion(owner.getId());
        warmDetail(q);

        mockMvc.perform(delete("/questions").cookie(login(owner)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"id\":\"%d\"}".formatted(q.getId())))
            .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));

        readDetail(q.getId()).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value(404));
    }

    @Test
    void batchDelete_failureMidChain_rollsBackAndKeepsCache() throws Exception {
        User admin = insertUser("adm", UserRoleEnums.ADMIN);
        long bankId = insertBank(admin);
        Question q = seedQuestion(admin.getId());
        seedAssociations(q.getId(), bankId, admin.getId());
        warmDetail(q);
        // 此时题目、题库关联、审核记录已在事务内删除，点赞查询才失败
        doThrow(new IllegalStateException("boom")).when(userThumbMapper).selectExistsThumbsByQuestionIds(anyList());

        batchDelete(login(admin), q.getId())
            .andExpect(status().isInternalServerError()).andExpect(jsonPath("$.code").value(500));

        assertThat(deletedOf(q.getId())).isZero();
        assertThat(countByQuestion("question_bank_question", q.getId())).isEqualTo(1);
        assertThat(countByQuestion("question_review", q.getId())).isEqualTo(1);
        assertThat(countByQuestion("user_thumb", q.getId())).isEqualTo(1);
        assertThat(countByQuestion("user_favourite", q.getId())).isEqualTo(1);
        assertDetailStillCached(q);
    }

    @Test
    void secondBatchFenceWriteFailsAndRollsBackBothDeletions() throws Exception {
        User admin = insertUser("adm", UserRoleEnums.ADMIN);
        long bankId = insertBank(admin);
        Question first = seedQuestion(admin.getId());
        Question second = seedQuestion(admin.getId());
        for (Question question : List.of(first, second)) {
            seedAssociations(question.getId(), bankId, admin.getId());
            warmDetail(question);
        }

        ValueOperations<String, String> values = spyValueOperations(redis);
        doThrow(new DataAccessResourceFailureException("second fence write failed")).when(values)
            .set(eq(fenceKey(second.getId())), any(String.class), eq(Duration.ofSeconds(360)));

        batchDelete(login(admin), first.getId(), second.getId())
            .andExpect(status().isInternalServerError()).andExpect(jsonPath("$.code").value(500));
        verify(values).set(eq(fenceKey(first.getId())), any(String.class), eq(Duration.ofSeconds(360)));

        for (Question question : List.of(first, second)) {
            assertThat(deletedOf(question.getId())).isZero();
            assertThat(countByQuestion("question_bank_question", question.getId())).isEqualTo(1);
            assertThat(countByQuestion("question_review", question.getId())).isEqualTo(1);
            assertThat(countByQuestion("user_thumb", question.getId())).isEqualTo(1);
            assertThat(countByQuestion("user_favourite", question.getId())).isEqualTo(1);
            assertDetailStillCached(question);
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void singleDeleteFailureMidChainPreservesCachedDetail(boolean adminRequest) throws Exception {
        User owner = insertUser("own", adminRequest ? UserRoleEnums.ADMIN : UserRoleEnums.NORMAL);
        Question question = seedQuestion(owner.getId());
        warmDetail(question);
        doThrow(new IllegalStateException("thumb query failed")).when(userThumbMapper)
            .selectList(any());

        String path = adminRequest ? "/questions/admin" : "/questions";
        mockMvc.perform(delete(path).cookie(login(owner)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"id\":\"%d\"}".formatted(question.getId())))
            .andExpect(status().isInternalServerError()).andExpect(jsonPath("$.code").value(500));

        searchQuestion(question.getId()).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.records[0].id").value(question.getId().toString()));
        assertDetailStillCached(question);
    }

    @Test
    void viewsQueuedBeforeDeletionDoNotUpdateSoftDeletedQuestion() throws Exception {
        User admin = insertUser("adm", UserRoleEnums.ADMIN);
        Question question = seedQuestion(admin.getId());
        warmDetail(question);

        mockMvc.perform(delete("/questions/admin").cookie(login(admin)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"id\":\"%d\"}".formatted(question.getId())))
            .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));

        viewSyncJob.sync();

        assertThat(jdbcTemplate.queryForObject("select view_num from question where id = ?",
            Integer.class, question.getId())).isZero();
    }

    @Test
    void batchDelete_onlyAlreadySoftDeletedQuestions_treatedAsNonexistent() throws Exception {
        User admin = insertUser("adm", UserRoleEnums.ADMIN);
        Question q = seedQuestion(admin.getId());
        jdbcTemplate.update("update question set deleted = id where id = ?", q.getId());

        batchDelete(login(admin), q.getId())
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value(400));
    }

    // ========== helpers ==========

    private static String fenceKey(Long id) {
        return "dawnward:cache:fence:question:" + id;
    }

    private void assertDetailStillCached(Question question) throws Exception {
        clearInvocations(questionMapper);
        readDetail(question.getId()).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.content").value(question.getContent()));
        verify(questionMapper, never()).selectById(question.getId());
    }

    private ResultActions readDetail(Long id) throws Exception {
        return mockMvc.perform(get("/questions/{id}", id.toString()));
    }

    private void warmDetail(Question question) throws Exception {
        readDetail(question.getId()).andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
    }

    private ResultActions batchDelete(Cookie admin, Long... ids) throws Exception {
        String body = "[" + String.join(",", java.util.Arrays.stream(ids).map(String::valueOf).toList()) + "]";
        return mockMvc.perform(delete("/questions/admin/batch").cookie(admin)
            .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions searchQuestion(long id) throws Exception {
        return mockMvc.perform(post("/questions/search").contentType(MediaType.APPLICATION_JSON)
            .content("""
                {"id":"%d","current":1,"pageSize":10}
                """.formatted(id)));
    }

    private long deletedOf(Long questionId) {
        return jdbcTemplate.queryForObject("select deleted from question where id = ?", Long.class, questionId);
    }

    private long countByQuestion(String table, Long questionId) {
        return jdbcTemplate.queryForObject(
            "select count(*) from " + table + " where question_id = ?", Long.class, questionId);
    }

    private void seedAssociations(Long questionId, long bankId, Long createUserId) {
        jdbcTemplate.update("insert into question_bank_question (id, question_bank_id, question_id, create_user_id) "
            + "values (?, ?, ?, ?)", nextId(), bankId, questionId, createUserId);
        jdbcTemplate.update("insert into question_review (id, question_id, reviewer_id, review_status) "
            + "values (?, ?, ?, ?)", nextId(), questionId, createUserId, APPROVED);
        insertThumb(questionId);
        jdbcTemplate.update("insert into user_favourite (id, user_id, question_id) values (?, ?, ?)",
            nextId(), nextId(), questionId);
    }

    private void insertThumb(Long questionId) {
        jdbcTemplate.update("insert into user_thumb (id, user_id, question_id) values (?, ?, ?)",
            nextId(), nextId(), questionId);
    }

    private static long nextId() {
        return ThreadLocalRandom.current().nextLong(1L << 40, Long.MAX_VALUE);
    }

    private long insertBank(User owner) {
        QuestionBank bank = new QuestionBank();
        bank.setTitle("del-bank-" + UUID.randomUUID());
        bank.setCreateUserId(owner.getId());
        questionBankMapper.insert(bank);
        return bank.getId();
    }

    private Question seedQuestion(Long createUserId) {
        String token = UUID.randomUUID().toString().replace("-", "");
        Question question = new Question();
        question.setTitle("delchain-" + token);
        question.setContent("content " + token);
        question.setAnswer("answer " + token);
        question.setCreateUserId(createUserId);
        question.setTags(List.of("delchain"));
        question.setDifficulty(1);
        question.setViewNum(0);
        question.setThumbNum(0);
        question.setFavourNum(0);
        question.setNeedVip(0);
        question.setReviewStatus(APPROVED);
        questionMapper.insert(question);
        seededQuestionIds.add(question.getId());
        return questionMapper.selectById(question.getId());
    }

    private User insertUser(String prefix, UserRoleEnums role) {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        User user = new User();
        user.setUserAccount(prefix + "_" + suffix);
        user.setUserPassword(BCrypt.withDefaults().hashToString(CommonConstant.BCRYPT_ROUNDS, PASSWORD.toCharArray()));
        user.setUserRole(role.getCode());
        user.setUserName(prefix + " " + suffix);
        userMapper.insert(user);
        return user;
    }

    private Cookie login(User user) throws Exception {
        MvcResult result = mockMvc.perform(post("/user/login")
                .header(HttpHeaders.USER_AGENT, USER_AGENT)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"userAccount":"%s","userPassword":"%s"}
                    """.formatted(user.getUserAccount(), PASSWORD)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200))
            .andReturn();
        Cookie cookie = result.getResponse().getCookie(SA_TOKEN_NAME);
        assertThat(cookie).isNotNull();
        return cookie;
    }
}
