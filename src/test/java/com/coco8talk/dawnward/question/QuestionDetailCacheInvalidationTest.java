package com.coco8talk.dawnward.question;

import at.favre.lib.crypto.bcrypt.BCrypt;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.coco8talk.dawnward.AbstractIntegrationTest;
import com.coco8talk.dawnward.auth.api.UserRoleEnums;
import com.coco8talk.dawnward.question.model.dto.EditQuestionDTO;
import com.coco8talk.dawnward.question.model.entity.Question;
import com.coco8talk.dawnward.question.mapper.QuestionMapper;
import com.coco8talk.dawnward.question.model.entity.QuestionReview;
import com.coco8talk.dawnward.question.mapper.QuestionReviewMapper;
import com.coco8talk.dawnward.question.service.QuestionService;
import com.coco8talk.dawnward.common.constant.CommonConstant;
import com.coco8talk.dawnward.common.cache.CacheStore;
import com.coco8talk.dawnward.common.cache.MultiLevelCache;
import com.coco8talk.dawnward.user.model.entity.User;
import com.coco8talk.dawnward.user.mapper.UserMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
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
    org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;
    @Autowired
    MockMvc mockMvc;
    @Autowired
    UserMapper userMapper;
    @Autowired
    QuestionMapper questionMapper;
    @Autowired
    QuestionService questionService;
    @Autowired
    CacheStore cacheStore;
    @Autowired
    TransactionTemplate transactionTemplate;

    @MockitoSpyBean
    QuestionReviewMapper questionReviewMapper;
    @MockitoSpyBean(name = "questionDetailCache")
    MultiLevelCache questionDetailCache;

    private final List<Long> seededQuestionIds = new ArrayList<>();

    @AfterEach
    void evictSeededKeys() {
        seededQuestionIds.forEach(id -> questionDetailCache.evict(detailKey(id)));
    }

    @Test
    void readDetail_questionSoftDeletedBeforeViewCounterUpdate_viewNumUnchanged() throws Exception {
        User owner = insertUser("own", UserRoleEnums.NORMAL);
        Question question = seedQuestion(owner.getId(), APPROVED);
        doAnswer(invocation -> {
            Object detail = invocation.callRealMethod();
            jdbcTemplate.update("update question set deleted = id where id = ?", question.getId());
            return detail;
        }).when(questionDetailCache).get(anyString(), any(), any());

        readDetail(question.getId());

        Long viewNum = jdbcTemplate.queryForObject(
            "select view_num from question where id = ?", Long.class, question.getId());
        assertThat(viewNum).isZero();
    }

    @Test
    void userEdit_afterCacheWarm_nextReadIsRejectedAndDatabaseHoldsNewContent() throws Exception {
        User owner = insertUser("own", UserRoleEnums.NORMAL);
        Question question = seedQuestion(owner.getId(), APPROVED);
        warmDetail(question);
        assertThat(cacheStore.get(detailKey(question.getId()))).isNotNull();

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
        assertThat(cacheStore.get(detailKey(question.getId()))).as("远端缓存未被驱逐").isNotNull();
        assertLocalStillCached(question.getId());
        readDetail(question.getId()).andExpect(status().isOk());
    }

    @Test
    void adminEditRolledBackByOuterTransaction_cacheIsNotEvicted() throws Exception {
        User admin = insertUser("adm", UserRoleEnums.ADMIN);
        Question question = seedQuestion(admin.getId(), APPROVED);
        warmDetail(question);
        EditQuestionDTO dto = new EditQuestionDTO();
        dto.setId(question.getId());
        dto.setTitle(question.getTitle());
        dto.setContent("should roll back");
        dto.setAnswer(question.getAnswer());
        dto.setDifficulty(1);
        dto.setTags(List.of("inval"));

        assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
            questionService.adminEditQuestion(dto);
            throw new IllegalStateException("rollback");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(questionMapper.selectById(question.getId()).getContent()).isEqualTo(question.getContent());
        assertThat(cacheStore.get(detailKey(question.getId()))).as("远端缓存未被驱逐").isNotNull();
        assertLocalStillCached(question.getId());
        readDetail(question.getId()).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.content").value(question.getContent()));
    }

    // ========== helpers ==========

    private static String detailKey(Long id) {
        return "question:detail:" + id;
    }

    /** 删除远端键后再读:若本地仍命中则不回源也不重填远端,远端保持为空。 */
    private void assertLocalStillCached(Long id) throws Exception {
        cacheStore.delete(detailKey(id));
        readDetail(id).andExpect(status().isOk());
        assertThat(cacheStore.get(detailKey(id))).as("本地命中:未回源、未重填远端").isNull();
    }

    private ResultActions readDetail(Long id) throws Exception {
        return mockMvc.perform(get("/questions/{id}", id.toString()));
    }

    private void warmDetail(Question question) throws Exception {
        questionDetailCache.evict(detailKey(question.getId()));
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
