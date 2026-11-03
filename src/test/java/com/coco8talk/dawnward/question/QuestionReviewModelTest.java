package com.coco8talk.dawnward.question;

import at.favre.lib.crypto.bcrypt.BCrypt;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.coco8talk.dawnward.AbstractIntegrationTest;
import com.coco8talk.dawnward.auth.api.UserRoleEnums;
import com.coco8talk.dawnward.question.model.entity.QuestionBank;
import com.coco8talk.dawnward.question.mapper.QuestionBankMapper;
import com.coco8talk.dawnward.question.model.entity.Question;
import com.coco8talk.dawnward.question.mapper.QuestionMapper;
import com.coco8talk.dawnward.question.model.entity.QuestionReview;
import com.coco8talk.dawnward.question.mapper.QuestionReviewMapper;
import com.coco8talk.dawnward.common.constant.CommonConstant;
import com.coco8talk.dawnward.user.model.entity.User;
import com.coco8talk.dawnward.user.mapper.UserMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 审核模型：审核状态是可见性的唯一依据；审核记录只追加；审核请求携带期望版本，版本不符返回 409。
 */
@AutoConfigureMockMvc
class QuestionReviewModelTest extends AbstractIntegrationTest {

    private static final String USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";
    private static final String PASSWORD = "Passw0rd123";
    private static final int PENDING = 0;
    private static final int APPROVED = 1;
    private static final int REJECTED = 2;

    @Autowired
    MockMvc mockMvc;
    @Autowired
    ObjectMapper objectMapper;
    @Autowired
    UserMapper userMapper;
    @Autowired
    QuestionMapper questionMapper;
    @Autowired
    QuestionReviewMapper questionReviewMapper;
    @Autowired
    QuestionBankMapper questionBankMapper;
    @Autowired
    JdbcTemplate jdbc;

    private final String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
    private User author;
    private User admin;
    private User admin2;

    @BeforeEach
    void createUsers() {
        author = insertUser("aut", UserRoleEnums.NORMAL);
        admin = insertUser("adm", UserRoleEnums.ADMIN);
        admin2 = insertUser("ad2", UserRoleEnums.ADMIN);
    }

    @Test
    void createQuestion_writesNoReviewRecord_andIsPending() throws Exception {
        Cookie authorCookie = login(author);

        long id = createQuestion(authorCookie, "create");

        Question question = questionMapper.selectById(id);
        assertThat(question.getReviewStatus()).isEqualTo(PENDING);
        assertThat(question.getVersion()).isEqualTo(1);
        assertThat(reviews(id)).isEmpty();
    }

    @Test
    void approveRejectApprove_keepsThreeRecordsWithReviewerAndTime() throws Exception {
        Cookie authorCookie = login(author);
        Cookie adminCookie = login(admin);
        Cookie admin2Cookie = login(admin2);
        long id = createQuestion(authorCookie, "three");

        review(adminCookie, id, adminVersion(adminCookie, id), APPROVED, "ok1").andExpectOk();
        review(admin2Cookie, id, adminVersion(adminCookie, id), REJECTED, "no").andExpectOk();
        review(adminCookie, id, adminVersion(adminCookie, id), APPROVED, "ok2").andExpectOk();

        List<QuestionReview> records = reviews(id);
        assertThat(records).hasSize(3);
        assertThat(records).extracting(QuestionReview::getReviewStatus).containsExactly(APPROVED, REJECTED, APPROVED);
        assertThat(records).extracting(QuestionReview::getReviewerId)
            .containsExactly(admin.getId(), admin2.getId(), admin.getId());
        assertThat(records).extracting(QuestionReview::getReviewMessage).containsExactly("ok1", "no", "ok2");
        assertThat(records).allSatisfy(r -> assertThat(r.getReviewTime()).isNotNull());
        Question question = questionMapper.selectById(id);
        assertThat(question.getReviewStatus()).isEqualTo(APPROVED);
        assertThat(question.getVersion()).isEqualTo(4);

        // 多条记录下：最新审核信息、管理分页、记录分页、待审数量均正常
        JsonNode row = adminRow(adminCookie, id);
        assertThat(row.at("/reviewVo/reviewMessage").asText()).isEqualTo("ok2");
        assertThat(row.at("/reviewVo/reviewerId").asText()).isEqualTo(String.valueOf(admin.getId()));
        assertThat(row.at("/reviewVo/questionVersion").asInt()).isEqualTo(4);
        assertThat(row.at("/reviewStatus").asInt()).isEqualTo(APPROVED);
        JsonNode latest = json(mockMvc.perform(get("/question-reviews/questions/" + id)
            .cookie(adminCookie).header(HttpHeaders.USER_AGENT, USER_AGENT)).andReturn());
        assertThat(latest.at("/data/reviewMessage").asText()).isEqualTo("ok2");
        assertThat(latest.at("/data/questionVersion").asInt()).isEqualTo(4);
        JsonNode page = json(mockMvc.perform(post("/question-reviews/search")
            .cookie(adminCookie).header(HttpHeaders.USER_AGENT, USER_AGENT)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"questionId\":\"%d\",\"current\":1,\"pageSize\":10}".formatted(id))).andReturn());
        assertThat(page.at("/data/total").asInt()).isEqualTo(3);
        JsonNode rejected = json(mockMvc.perform(post("/question-reviews/search")
            .cookie(adminCookie).header(HttpHeaders.USER_AGENT, USER_AGENT)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"questionId\":\"%d\",\"reviewStatus\":2,\"current\":1,\"pageSize\":10}".formatted(id)))
            .andReturn());
        assertThat(rejected.at("/data/total").asInt()).isEqualTo(1);
    }

    @Test
    void sameTimestamp_latestRecordBrokenByIdDescending() throws Exception {
        Cookie adminCookie = login(admin);
        long id = createQuestion(login(author), "tie");
        java.time.LocalDateTime sameTime = java.time.LocalDateTime.now().withNano(0);
        QuestionReview older = record(id, REJECTED, "older", sameTime);
        QuestionReview newer = record(id, APPROVED, "newer", sameTime);
        assertThat(newer.getId()).isGreaterThan(older.getId());

        assertThat(adminRow(adminCookie, id).at("/reviewVo/reviewMessage").asText()).isEqualTo("newer");
        JsonNode latest = json(mockMvc.perform(get("/question-reviews/questions/" + id)
            .cookie(adminCookie).header(HttpHeaders.USER_AGENT, USER_AGENT)).andReturn());
        assertThat(latest.at("/data/reviewMessage").asText()).isEqualTo("newer");
    }

    @Test
    void pendingAsReviewAction_isRejectedWithoutSideEffects() throws Exception {
        Cookie adminCookie = login(admin);
        long id = createQuestion(login(author), "pendingAction");
        int version = adminVersion(adminCookie, id);

        MvcResult result = review(adminCookie, id, version, PENDING, "x").result();

        assertThat(result.getResponse().getStatus()).isEqualTo(400);
        assertThat(json(result).get("code").asInt()).isEqualTo(400);
        assertThat(reviews(id)).isEmpty();
        assertThat(questionMapper.selectById(id).getVersion()).isEqualTo(version);
    }

    @Test
    void missingVersion_isBadRequest() throws Exception {
        Cookie adminCookie = login(admin);
        long id = createQuestion(login(author), "noVersion");

        MvcResult result = mockMvc.perform(post("/question-reviews")
            .cookie(adminCookie).header(HttpHeaders.USER_AGENT, USER_AGENT)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"questionId\":\"%d\",\"reviewStatus\":1}".formatted(id))).andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(400);
        assertThat(json(result).get("code").asInt()).isEqualTo(400);
        assertThat(reviews(id)).isEmpty();
    }

    @Test
    void concurrentReviewWithSameVersion_onlyOneSucceeds() throws Exception {
        Cookie authorCookie = login(author);
        Cookie adminCookie = login(admin);
        Cookie admin2Cookie = login(admin2);
        long id = createQuestion(authorCookie, "race");
        int version = adminVersion(adminCookie, id);

        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<MvcResult> a = pool.submit(() -> {
                start.await();
                return review(adminCookie, id, version, APPROVED, "a").result();
            });
            Future<MvcResult> b = pool.submit(() -> {
                start.await();
                return review(admin2Cookie, id, version, REJECTED, "b").result();
            });
            start.countDown();
            List<MvcResult> results = List.of(a.get(), b.get());

            assertThat(results).extracting(r -> r.getResponse().getStatus()).containsExactlyInAnyOrder(200, 409);
            assertThat(results).extracting(r -> json(r).get("code").asInt()).containsExactlyInAnyOrder(200, 409);
        } finally {
            pool.shutdownNow();
        }
        List<QuestionReview> records = reviews(id);
        assertThat(records).hasSize(1);
        assertThat(questionMapper.selectById(id).getReviewStatus()).isEqualTo(records.get(0).getReviewStatus());
        assertThat(questionMapper.selectById(id).getVersion()).isEqualTo(version + 1);
    }

    @Test
    void editAfterRead_staleVersionConflicts_freshVersionSucceeds() throws Exception {
        Cookie authorCookie = login(author);
        Cookie adminCookie = login(admin);
        long id = createQuestion(authorCookie, "stale");
        int staleVersion = adminVersion(adminCookie, id);

        edit(authorCookie, id, "edited content").andExpectOk();

        MvcResult stale = review(adminCookie, id, staleVersion, APPROVED, "late").result();
        assertThat(stale.getResponse().getStatus()).isEqualTo(409);
        assertThat(json(stale).get("code").asInt()).isEqualTo(409);
        assertThat(reviews(id)).isEmpty();
        assertThat(questionMapper.selectById(id).getReviewStatus()).isEqualTo(PENDING);

        int freshVersion = adminVersion(adminCookie, id);
        assertThat(freshVersion).isEqualTo(staleVersion + 1);
        review(adminCookie, id, freshVersion, APPROVED, "ok").andExpectOk();
        assertThat(reviews(id)).hasSize(1);
        assertThat(questionMapper.selectById(id).getReviewStatus()).isEqualTo(APPROVED);
    }

    @Test
    void editApprovedQuestion_becomesPendingAndAdvancesVersion_withMultipleRecords() throws Exception {
        Cookie authorCookie = login(author);
        Cookie adminCookie = login(admin);
        long id = createQuestion(authorCookie, "reedit");
        review(adminCookie, id, adminVersion(adminCookie, id), REJECTED, "no").andExpectOk();
        review(adminCookie, id, adminVersion(adminCookie, id), APPROVED, "yes").andExpectOk();
        int before = questionMapper.selectById(id).getVersion();

        edit(authorCookie, id, "new content " + suffix).andExpectOk();

        Question question = questionMapper.selectById(id);
        assertThat(question.getContent()).isEqualTo("new content " + suffix);
        assertThat(question.getReviewStatus()).isEqualTo(PENDING);
        assertThat(question.getVersion()).isEqualTo(before + 1);
        assertThat(reviews(id)).hasSize(2);

        // 待审列表来自题目当前审核状态，并返回版本
        JsonNode pending = json(mockMvc.perform(get("/question-reviews/pending?current=1&pageSize=20")
            .cookie(adminCookie).header(HttpHeaders.USER_AGENT, USER_AGENT)).andReturn());
        JsonNode item = findByQuestionId(pending.at("/data/records"), id);
        assertThat(item).isNotNull();
        assertThat(item.get("version").asInt()).isEqualTo(before + 1);
        assertThat(item.get("questionContent").asText()).isEqualTo("new content " + suffix);
    }

    @Test
    void editApprovedQuestion_cachedDetailNoLongerVisible() throws Exception {
        Cookie authorCookie = login(author);
        Cookie adminCookie = login(admin);
        long id = createQuestion(authorCookie, "cachedVisibility");
        review(adminCookie, id, adminVersion(adminCookie, id), APPROVED, "ok").andExpectOk();

        // 先读一次详情，把已通过的 VO 放进缓存
        mockMvc.perform(get("/questions/{id}", id)).andExpect(status().isOk());

        edit(authorCookie, id, "hidden content " + suffix).andExpectOk();

        // 编辑后题目进入待审核：已缓存的已通过详情不得继续对外可见
        mockMvc.perform(get("/questions/{id}", id))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value(403));
    }

    @Test
    void adminEdit_advancesVersionWithoutChangingReviewStatus() throws Exception {
        Cookie adminCookie = login(admin);
        long id = createQuestion(login(author), "adminEdit");
        review(adminCookie, id, adminVersion(adminCookie, id), APPROVED, "ok").andExpectOk();
        int before = questionMapper.selectById(id).getVersion();

        mockMvc.perform(put("/questions/admin")
            .cookie(adminCookie).header(HttpHeaders.USER_AGENT, USER_AGENT)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"id\":\"%d\",\"content\":\"admin edited\"}".formatted(id))).andReturn();

        Question question = questionMapper.selectById(id);
        assertThat(question.getContent()).isEqualTo("admin edited");
        assertThat(question.getReviewStatus()).isEqualTo(APPROVED);
        assertThat(question.getVersion()).isEqualTo(before + 1);
    }

    @Test
    void batchDelete_withQuestionsWithoutReviewRecords_succeeds() throws Exception {
        Cookie adminCookie = login(admin);
        QuestionBank bank = new QuestionBank();
        bank.setTitle("bank-" + suffix);
        bank.setCreateUserId(admin.getId());
        questionBankMapper.insert(bank);
        long id = createQuestion(login(author), "batchDel", bank.getId());

        MvcResult result = mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
            .delete("/questions/admin/batch")
            .cookie(adminCookie).header(HttpHeaders.USER_AGENT, USER_AGENT)
            .contentType(MediaType.APPLICATION_JSON)
            .content("[\"%d\"]".formatted(id))).andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(json(result).get("code").asInt()).isEqualTo(200);
        assertThat(questionMapper.selectById(id)).isNull();
    }

    // ========== 编辑时间：只在用户或管理员编辑内容时刷新 ==========

    @Test
    void userEditingContent_refreshesEditTime() throws Exception {
        Cookie authorCookie = login(author);
        long id = createQuestion(authorCookie, "etUser");
        LocalDateTime longAgo = resetEditTime(id);

        edit(authorCookie, id, "edited " + suffix).andExpectOk();

        assertThat(editTime(id)).isAfter(longAgo);
    }

    @Test
    void adminEditingContent_refreshesEditTime() throws Exception {
        Cookie adminCookie = login(admin);
        long id = createQuestion(login(author), "etAdmin");
        LocalDateTime longAgo = resetEditTime(id);

        mockMvc.perform(put("/questions/admin")
            .cookie(adminCookie).header(HttpHeaders.USER_AGENT, USER_AGENT)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"id\":\"%d\",\"content\":\"admin edited\"}".formatted(id))).andReturn();

        assertThat(editTime(id)).isAfter(longAgo);
    }

    @Test
    void reviewing_keepsEditTime() throws Exception {
        Cookie adminCookie = login(admin);
        long id = createQuestion(login(author), "etReview");
        LocalDateTime longAgo = resetEditTime(id);

        review(adminCookie, id, adminVersion(adminCookie, id), APPROVED, "ok").andExpectOk();

        assertThat(questionMapper.selectById(id).getReviewStatus()).isEqualTo(APPROVED);
        assertThat(editTime(id)).isEqualTo(longAgo);
    }

    @Test
    void thumbAndFavouriteCountChanges_keepEditTime() throws Exception {
        Cookie authorCookie = login(author);
        Cookie adminCookie = login(admin);
        long id = createQuestion(authorCookie, "etCount");
        review(adminCookie, id, adminVersion(adminCookie, id), APPROVED, "ok").andExpectOk();
        LocalDateTime longAgo = resetEditTime(id);

        mockMvc.perform(post("/thumbs/questions/{id}", String.valueOf(id))
                .cookie(authorCookie).header(HttpHeaders.USER_AGENT, USER_AGENT))
            .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
        mockMvc.perform(post("/favourites/questions/{id}", String.valueOf(id))
                .cookie(authorCookie).header(HttpHeaders.USER_AGENT, USER_AGENT))
            .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));

        Question question = questionMapper.selectById(id);
        assertThat(question.getThumbNum()).isEqualTo(1);
        assertThat(question.getFavourNum()).isEqualTo(1);
        assertThat(editTime(id)).isEqualTo(longAgo);
    }

    // ========== helpers ==========

    private record Outcome(MvcResult result) {
        void andExpectOk() throws Exception {
            assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isEqualTo(200);
            assertThat(new ObjectMapper().readTree(result.getResponse().getContentAsString()).get("code").asInt())
                .isEqualTo(200);
        }
    }

    /** 把 edit_time 置为一天前并返回该值，便于区分“刷新”与“未刷新”。 */
    private LocalDateTime resetEditTime(long id) {
        LocalDateTime longAgo = LocalDateTime.now().minusDays(1).withNano(0);
        jdbc.update("update question set edit_time = ? where id = ?", longAgo, id);
        return longAgo;
    }

    private LocalDateTime editTime(long id) {
        return jdbc.queryForObject("select edit_time from question where id = ?", LocalDateTime.class, id);
    }

    private Outcome review(Cookie cookie, long questionId, int version, int status, String message) throws Exception {
        return new Outcome(mockMvc.perform(post("/question-reviews")
            .cookie(cookie).header(HttpHeaders.USER_AGENT, USER_AGENT)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"questionId\":\"%d\",\"version\":%d,\"reviewStatus\":%d,\"reviewMessage\":\"%s\"}"
                .formatted(questionId, version, status, message))).andReturn());
    }

    private Outcome edit(Cookie cookie, long questionId, String content) throws Exception {
        return new Outcome(mockMvc.perform(put("/questions")
            .cookie(cookie).header(HttpHeaders.USER_AGENT, USER_AGENT)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"id\":\"%d\",\"content\":\"%s\"}".formatted(questionId, content))).andReturn());
    }

    private long createQuestion(Cookie cookie, String tag) throws Exception {
        return createQuestion(cookie, tag, null);
    }

    private long createQuestion(Cookie cookie, String tag, Long questionBankId) throws Exception {
        String bankField = questionBankId == null ? "" : ",\"questionBankId\":\"" + questionBankId + "\"";
        MvcResult result = mockMvc.perform(post("/questions")
            .cookie(cookie).header(HttpHeaders.USER_AGENT, USER_AGENT)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"title\":\"%s-%s\",\"content\":\"content\",\"answer\":\"answer\",\"difficulty\":1%s}"
                .formatted(tag, suffix, bankField))).andReturn();
        JsonNode body = json(result);
        assertThat(body.get("code").asInt()).as(body.toString()).isEqualTo(200);
        return body.get("data").asLong();
    }

    private JsonNode adminRow(Cookie adminCookie, long id) throws Exception {
        JsonNode body = json(mockMvc.perform(post("/questions/admin/search")
            .cookie(adminCookie).header(HttpHeaders.USER_AGENT, USER_AGENT)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"id\":\"%d\",\"current\":1,\"pageSize\":10}".formatted(id))).andReturn());
        JsonNode row = findByQuestionId(body.at("/data/records"), id);
        assertNotNull(row, body.toString());
        return row;
    }

    private int adminVersion(Cookie adminCookie, long id) throws Exception {
        return adminRow(adminCookie, id).get("version").asInt();
    }

    private JsonNode findByQuestionId(JsonNode records, long id) {
        for (JsonNode node : records) {
            String value = node.has("questionId") ? node.get("questionId").asText() : node.get("id").asText();
            if (value.equals(String.valueOf(id))) {
                return node;
            }
        }
        return null;
    }

    private List<QuestionReview> reviews(long questionId) {
        return questionReviewMapper.selectList(Wrappers.lambdaQuery(QuestionReview.class)
            .eq(QuestionReview::getQuestionId, questionId)
            .orderByAsc(QuestionReview::getReviewTime).orderByAsc(QuestionReview::getId));
    }

    private QuestionReview record(long questionId, int status, String message, java.time.LocalDateTime time) {
        QuestionReview review = new QuestionReview();
        review.setQuestionId(questionId);
        review.setReviewerId(admin.getId());
        review.setReviewStatus(status);
        review.setReviewMessage(message);
        review.setReviewTime(time);
        questionReviewMapper.insert(review);
        return review;
    }

    private JsonNode json(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private User insertUser(String prefix, UserRoleEnums role) {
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
                .content("{\"userAccount\":\"%s\",\"userPassword\":\"%s\"}".formatted(user.getUserAccount(), PASSWORD)))
            .andReturn();
        Cookie cookie = result.getResponse().getCookie("dawnward");
        assertNotNull(cookie, "login must set the Sa-Token session cookie");
        return cookie;
    }
}
