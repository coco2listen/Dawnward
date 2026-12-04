package com.coco8talk.dawnward.question;

import at.favre.lib.crypto.bcrypt.BCrypt;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.coco8talk.dawnward.AbstractIntegrationTest;
import com.coco8talk.dawnward.auth.api.UserRoleEnums;
import com.coco8talk.dawnward.question.model.entity.Question;
import com.coco8talk.dawnward.question.mapper.QuestionMapper;
import com.coco8talk.dawnward.question.model.entity.QuestionReview;
import com.coco8talk.dawnward.question.mapper.QuestionReviewMapper;
import com.coco8talk.dawnward.common.constant.CommonConstant;
import com.coco8talk.dawnward.user.model.entity.User;
import com.coco8talk.dawnward.user.mapper.UserMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static com.coco8talk.dawnward.RedisTestSupport.spyValueOperations;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 题目编辑与审核改判提交后失效详情缓存（回滚不失效）：全程走 HTTP，并用 mapper 断言数据库最终状态。
 *
 * <p>HTTP 状态码与 {@code ApiResponse.code} 一致（ADR 0001），错误响应两者都断言。
 * 每个用例使用唯一题目与用户，并在结束时清理其缓存键。
 */
@AutoConfigureMockMvc
class QuestionDetailCacheInvalidationTest extends AbstractIntegrationTest {

    private static final String USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";
    private static final String SA_TOKEN_NAME = "dawnward";
    private static final String PASSWORD = "Passw0rd123";
    private static final int PENDING = 0;
    private static final int APPROVED = 1;
    private static final int REJECTED = 2;

    @Autowired
    MockMvc mockMvc;
    @Autowired
    UserMapper userMapper;
    @MockitoSpyBean
    QuestionMapper questionMapper;
    @MockitoSpyBean
    StringRedisTemplate redis;
    @Autowired
    TransactionTemplate transactionTemplate;

    @MockitoSpyBean
    QuestionReviewMapper questionReviewMapper;

    private final List<Long> seededQuestionIds = new ArrayList<>();

    @AfterEach
    void evictSeededKeys() {
        for (Long id : seededQuestionIds) {
            redis.delete(List.of(detailKey(id), fenceKey(id), "dawnward:question:view:delta:" + id));
        }
    }

    @Test
    void userEdit_afterCacheWarm_nextReadIsRejectedAndDatabaseHoldsNewContent() throws Exception {
        User owner = insertUser("own", UserRoleEnums.NORMAL);
        Question question = seedQuestion(owner.getId(), APPROVED);
        warmDetail(question);

        mockMvc.perform(put("/questions").cookie(login(owner)).contentType(MediaType.APPLICATION_JSON)
                .content(editBody(question.getId(), "edited content")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200));

        readDetail(question.getId()).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value(403));
        Question stored = questionMapper.selectById(question.getId());
        assertThat(stored.getContent()).isEqualTo("edited content");
        assertThat(stored.getReviewStatus()).isEqualTo(PENDING);
        assertThat(stored.getVersion()).isEqualTo(question.getVersion() + 1);
    }

    @Test
    void adminEdit_afterCacheWarm_nextReadShowsNewContent() throws Exception {
        User admin = insertUser("adm", UserRoleEnums.ADMIN);
        Question question = seedQuestion(admin.getId(), APPROVED);
        warmDetail(question);

        mockMvc.perform(put("/questions/admin").cookie(login(admin)).contentType(MediaType.APPLICATION_JSON)
                .content(editBody(question.getId(), "admin edited")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200));

        readDetail(question.getId()).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.content").value("admin edited"));
        Question stored = questionMapper.selectById(question.getId());
        assertThat(stored.getContent()).isEqualTo("admin edited");
        assertThat(stored.getReviewStatus()).isEqualTo(APPROVED);
    }

    @Test
    void reviewRejectAndReapprove_afterCacheWarm_nextReadReflectsNewStatusImmediately() throws Exception {
        User admin = insertUser("adm", UserRoleEnums.ADMIN);
        Cookie adminCookie = login(admin);
        Question question = seedQuestion(admin.getId(), APPROVED);
        warmDetail(question);

        review(adminCookie, question.getId(), question.getVersion(), REJECTED, "不合格")
            .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
        readDetail(question.getId()).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value(403));
        Question rejected = questionMapper.selectById(question.getId());
        assertThat(rejected.getReviewStatus()).isEqualTo(REJECTED);

        review(adminCookie, question.getId(), rejected.getVersion(), APPROVED, "改判通过")
            .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
        readDetail(question.getId()).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.content").value(question.getContent()));

        assertThat(questionMapper.selectById(question.getId()).getReviewStatus()).isEqualTo(APPROVED);
        assertThat(reviewRecords(question.getId())).extracting(QuestionReview::getReviewStatus)
            .containsExactlyInAnyOrder(REJECTED, APPROVED);
    }

    @Test
    void reviewRolledBack_cacheIsNotEvictedAndDatabaseUnchanged() throws Exception {
        User admin = insertUser("adm", UserRoleEnums.ADMIN);
        Question question = seedQuestion(admin.getId(), APPROVED);
        warmDetail(question);
        doThrow(new IllegalStateException("boom")).when(questionReviewMapper).insert(any(QuestionReview.class));

        review(login(admin), question.getId(), question.getVersion(), REJECTED, "将回滚")
            .andExpect(status().isInternalServerError()).andExpect(jsonPath("$.code").value(500));

        Question stored = questionMapper.selectById(question.getId());
        assertThat(stored.getReviewStatus()).isEqualTo(APPROVED);
        assertThat(stored.getVersion()).isEqualTo(question.getVersion());
        assertThat(reviewRecords(question.getId())).isEmpty();
        assertDetailStillCached(question);
    }

    @Test
    void adminEditRolledBackByOuterTransaction_cacheIsNotEvicted() throws Exception {
        User admin = insertUser("adm", UserRoleEnums.ADMIN);
        Question question = seedQuestion(admin.getId(), APPROVED);
        warmDetail(question);
        Cookie cookie = login(admin);
        transactionTemplate.executeWithoutResult(transaction -> {
            try {
                adminEdit(cookie, editBody(question.getId(), "should roll back"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
            transaction.setRollbackOnly();
        });

        assertThat(questionMapper.selectById(question.getId()).getContent()).isEqualTo(question.getContent());
        assertDetailStillCached(question);
    }

    @Test
    void failedFenceWriteRollsBackAdminEditAndPreservesCachedAnswer() throws Exception {
        User admin = insertUser("adm", UserRoleEnums.ADMIN);
        Question question = seedQuestion(admin.getId(), APPROVED);
        warmDetail(question);
        ValueOperations<String, String> values = spyValueOperations(redis);
        doAnswer(invocation -> {
            invocation.callRealMethod();
            throw new DataAccessResourceFailureException("fence write response lost");
        }).when(values).set(eq(fenceKey(question.getId())), any(String.class), eq(Duration.ofSeconds(360)));

        Cookie cookie = login(admin);
        adminEdit(cookie, restrictedEdit(question.getId()))
            .andExpect(status().isInternalServerError()).andExpect(jsonPath("$.code").value(500));

        mockMvc.perform(post("/questions/admin/search").cookie(cookie).contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"id":"%d","current":1,"pageSize":10}
                    """.formatted(question.getId())))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.records[0].id").value(question.getId().toString()))
            .andExpect(jsonPath("$.data.records[0].needVip").value(0))
            .andExpect(jsonPath("$.data.records[0].version").value(question.getVersion()));
        assertDetailStillCached(question);
    }

    @Test
    void detailDeletionFailureAfterCommitStillMasksRestrictedAnswer() throws Exception {
        User admin = insertUser("adm", UserRoleEnums.ADMIN);
        Question question = seedQuestion(admin.getId(), APPROVED);
        warmDetail(question);
        doThrow(new DataAccessResourceFailureException("detail deletion failed")).when(redis)
            .delete(detailKey(question.getId()));

        adminEdit(login(admin), restrictedEdit(question.getId()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));

        for (int read = 0; read < 2; read++) {
            readDetail(question.getId()).andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.answer").value("该题目答案仅VIP用户可见"));
        }
    }

    @ParameterizedTest
    @EnumSource(AccessChange.class)
    void committedAccessChangeDiscardsAlreadyLoadedPublicDetail(AccessChange change) throws Exception {
        User owner = insertUser("own", UserRoleEnums.NORMAL);
        User admin = insertUser("adm", UserRoleEnums.ADMIN);
        Cookie writer = login(change == AccessChange.USER_EDIT || change == AccessChange.USER_DELETE ? owner : admin);
        Question question = seedQuestion(owner.getId(), APPROVED);

        CountDownLatch loadedOldDetail = new CountDownLatch(1);
        CountDownLatch releaseOldRead = new CountDownLatch(1);
        AtomicBoolean firstRead = new AtomicBoolean(true);
        var readerExecutor = Executors.newSingleThreadExecutor();
        var mapperDelegate = mockingDetails(questionMapper).getMockCreationSettings().getDefaultAnswer();
        doAnswer(invocation -> {
            Object detail = mapperDelegate.answer(invocation);
            if (firstRead.compareAndSet(true, false)) {
                loadedOldDetail.countDown();
                assertThat(releaseOldRead.await(8, TimeUnit.SECONDS)).isTrue();
            }
            return detail;
        }).when(questionMapper).selectById(question.getId());

        try {
            var inFlight = readerExecutor.submit(() -> {
                assertChangedDetail(question.getId(), change);
                return null;
            });
            assertThat(loadedOldDetail.await(5, TimeUnit.SECONDS)).isTrue();

            commitAccessChange(change, question, writer)
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
            releaseOldRead.countDown();
            inFlight.get(8, TimeUnit.SECONDS);

            assertChangedDetail(question.getId(), change);
        } finally {
            releaseOldRead.countDown();
            readerExecutor.shutdownNow();
        }
    }

    private enum AccessChange {
        ADMIN_DELETE(404), USER_DELETE(404), BATCH_DELETE(404), USER_EDIT(403), REVIEW_REJECT(403), RESTRICT_ANSWER(200);

        final int expectedStatus;

        AccessChange(int expectedStatus) {
            this.expectedStatus = expectedStatus;
        }
    }

    private ResultActions commitAccessChange(AccessChange change, Question question, Cookie writer) throws Exception {
        long id = question.getId();
        String deleteBody = "{\"id\":\"%d\"}".formatted(id);
        MockHttpServletRequestBuilder request = switch (change) {
            case ADMIN_DELETE -> delete("/questions/admin").content(deleteBody);
            case USER_DELETE -> delete("/questions").content(deleteBody);
            case BATCH_DELETE -> delete("/questions/admin/batch").content("[%d]".formatted(id));
            case USER_EDIT -> put("/questions").content(editBody(id, "edited content"));
            case REVIEW_REJECT -> post("/question-reviews").content("""
                {"questionId":%d,"version":%d,"reviewStatus":2,"reviewMessage":"并发改判拒绝"}
                """.formatted(id, question.getVersion()));
            case RESTRICT_ANSWER -> put("/questions/admin").content(restrictedEdit(id));
        };
        return mockMvc.perform(request.cookie(writer).contentType(MediaType.APPLICATION_JSON));
    }

    private void assertChangedDetail(long id, AccessChange change) throws Exception {
        ResultActions detail = readDetail(id).andExpect(status().is(change.expectedStatus))
            .andExpect(jsonPath("$.code").value(change.expectedStatus));
        if (change == AccessChange.RESTRICT_ANSWER) {
            detail.andExpect(jsonPath("$.data.answer").value("该题目答案仅VIP用户可见"));
        }
    }

    private static String detailKey(Long id) {
        return "dawnward:cache:question:detail:" + id;
    }

    private static String fenceKey(Long id) {
        return "dawnward:cache:fence:question:" + id;
    }

    private void assertDetailStillCached(Question question) throws Exception {
        clearInvocations(questionMapper);
        readDetail(question.getId()).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.content").value(question.getContent()))
            .andExpect(jsonPath("$.data.answer").value(question.getAnswer()));
        verify(questionMapper, never()).selectById(question.getId());
    }

    private ResultActions adminEdit(Cookie cookie, String body) throws Exception {
        return mockMvc.perform(put("/questions/admin").cookie(cookie).contentType(MediaType.APPLICATION_JSON)
            .content(body));
    }

    private String restrictedEdit(Long id) {
        return """
            {"id":%d,"needVip":1,"title":"restricted-%d","content":"restricted content",
             "answer":"restricted answer","difficulty":1,"tags":["inval"]}
            """.formatted(id, id);
    }

    private ResultActions readDetail(Long id) throws Exception {
        return mockMvc.perform(get("/questions/{id}", id.toString()));
    }

    private void warmDetail(Question question) throws Exception {
        readDetail(question.getId()).andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200))
            .andExpect(jsonPath("$.data.content").value(question.getContent()));
    }

    private ResultActions review(Cookie admin, Long questionId, Integer version, int reviewStatus, String message)
        throws Exception {
        return mockMvc.perform(post("/question-reviews").cookie(admin).contentType(MediaType.APPLICATION_JSON)
            .content("""
                {"questionId":%d,"version":%d,"reviewStatus":%d,"reviewMessage":"%s"}
                """.formatted(questionId, version, reviewStatus, message)));
    }

    private String editBody(Long id, String content) {
        return """
            {"id":%d,"title":"edited-%s","content":"%s","answer":"edited answer","difficulty":1,"tags":["inval"]}
            """.formatted(id, UUID.randomUUID().toString().substring(0, 8), content);
    }

    private List<QuestionReview> reviewRecords(Long questionId) {
        return questionReviewMapper.selectList(
            new LambdaQueryWrapper<QuestionReview>().eq(QuestionReview::getQuestionId, questionId));
    }

    private Question seedQuestion(Long createUserId, int reviewStatus) {
        String token = UUID.randomUUID().toString().replace("-", "");
        Question question = new Question();
        question.setTitle("inval-" + token);
        question.setContent("content " + token);
        question.setAnswer("answer " + token);
        question.setCreateUserId(createUserId);
        question.setTags(List.of("inval"));
        question.setDifficulty(1);
        question.setViewNum(0);
        question.setThumbNum(0);
        question.setFavourNum(0);
        question.setNeedVip(0);
        question.setReviewStatus(reviewStatus);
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
