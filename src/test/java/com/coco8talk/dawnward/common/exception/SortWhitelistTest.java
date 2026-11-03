package com.coco8talk.dawnward.common.exception;

import at.favre.lib.crypto.bcrypt.BCrypt;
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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Function;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 排序字段白名单：题目、题库、审核、用户查询都只接受接口白名单内的字段与 ascend/descend，
 * 其余一律 400。全程走 HTTP，并用 mapper 断言数据库最终状态。
 *
 * <p>每个用例用唯一 token 圈定自己的数据，避免共享库中其他数据干扰排序断言。
 */
@AutoConfigureMockMvc
class SortWhitelistTest extends AbstractIntegrationTest {

    private static final String USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";
    private static final String SA_TOKEN_NAME = "dawnward";
    private static final String PASSWORD = "Passw0rd123";

    /** 被拒绝的排序字段：未知字段、注释序列、注入字符、以及各接口白名单之外的真实列。 */
    private static final List<String> BAD_FIELDS = List.of(
        "noSuchField", "id--", "id/*x*/", "id;drop", "id#", "id desc", "id,title", "user_password", "ID");
    /** 被拒绝的排序方向。 */
    private static final List<String> BAD_ORDERS = List.of("desc", "asc", "ASC", "DESC", "ascending", "undefined", "ascend;", "ascend--");

    @Autowired
    MockMvc mockMvc;
    @Autowired
    ObjectMapper objectMapper;
    @Autowired
    UserMapper userMapper;
    @Autowired
    QuestionMapper questionMapper;
    @Autowired
    QuestionBankMapper questionBankMapper;
    @Autowired
    QuestionReviewMapper questionReviewMapper;
    @Autowired
    JdbcTemplate jdbcTemplate;

    /** 一次用例的种子数据：每类三行，数值字段与插入顺序刻意不一致。 */
    private final class Fixture {
        final String token = UUID.randomUUID().toString().replace("-", "");
        /** 用户名最长 20 个字符，用户数据用较短的 token。 */
        final String userToken = token.substring(0, 16);
        final long reviewerId = ThreadLocalRandom.current().nextLong(1_000_000_000L, Long.MAX_VALUE / 2);
        final Cookie admin;
        final List<Long> questionIds = new ArrayList<>();
        final List<Long> bankIds = new ArrayList<>();
        final List<Long> reviewIds = new ArrayList<>();
        final List<Long> userIds = new ArrayList<>();

        Fixture() throws Exception {
            User adminUser = insertUser("adm", UserRoleEnums.ADMIN, "zz" + token.substring(0, 8));
            admin = login(adminUser);

            int[] views = {30, 10, 20};
            int[] difficulties = {2, 3, 1};
            for (int i = 0; i < 3; i++) {
                Question question = new Question();
                question.setTitle("qt" + (char) ('b' + (i + 1) % 3) + " " + token);
                question.setContent("content " + token);
                question.setAnswer("answer " + token);
                question.setCreateUserId(adminUser.getId());
                question.setTags(List.of("sort-whitelist"));
                question.setDifficulty(difficulties[i]);
                question.setViewNum(views[i]);
                question.setThumbNum(0);
                question.setFavourNum(0);
                question.setNeedVip(0);
                question.setReviewStatus(1);
                questionMapper.insert(question);
                questionIds.add(question.getId());
            }

            int[] counts = {5, 50, 15};
            for (int i = 0; i < 3; i++) {
                QuestionBank bank = new QuestionBank();
                bank.setTitle("bk" + (char) ('c' - i) + " " + token);
                bank.setDescription("desc " + token);
                bank.setCreateUserId(adminUser.getId());
                questionBankMapper.insert(bank);
                bankIds.add(bank.getId());
                // 题目数由关联行数实时计算：按目标数量写入关联行
                for (int n = 0; n < counts[i]; n++) {
                    jdbcTemplate.update("insert into question_bank_question (id, question_bank_id, question_id, create_user_id) "
                        + "values (?, ?, ?, ?)", ThreadLocalRandom.current().nextLong(1L << 40, Long.MAX_VALUE),
                        bank.getId(), ThreadLocalRandom.current().nextLong(1L << 40, Long.MAX_VALUE), adminUser.getId());
                }
            }

            int[] statuses = {2, 0, 1};
            LocalDateTime base = LocalDateTime.now().withNano(0).minusDays(30);
            for (int i = 0; i < 3; i++) {
                QuestionReview review = new QuestionReview();
                review.setQuestionId(questionIds.get(i));
                review.setReviewerId(reviewerId);
                review.setReviewStatus(statuses[i]);
                review.setReviewMessage("msg " + token);
                review.setReviewTime(base.plusDays(i == 0 ? 5 : i == 1 ? 1 : 3));
                questionReviewMapper.insert(review);
                reviewIds.add(review.getId());
            }

            for (int i = 0; i < 3; i++) {
                userIds.add(insertUser("usr", UserRoleEnums.NORMAL, (char) ('c' - i) + "u" + userToken).getId());
            }
        }

        List<Question> questions() {
            return questionMapper.selectByIds(questionIds);
        }

        List<QuestionBank> banks() {
            return questionBankMapper.selectByIds(bankIds);
        }

        List<QuestionReview> reviews() {
            return questionReviewMapper.selectByIds(reviewIds);
        }

        List<User> users() {
            return userMapper.selectByIds(userIds);
        }
    }

    /** 一个带排序的查询接口：路径、圈定本用例数据的过滤条件、从种子数据读取的快照。 */
    private record Endpoint(String name, String path, Function<Fixture, Map<String, Object>> scope,
                            Function<Fixture, List<?>> snapshot) {
        @Override
        public String toString() {
            return name;
        }
    }

    private static final Endpoint QUESTION_SEARCH = new Endpoint("POST /questions/search", "/questions/search",
        f -> Map.of("title", f.token), Fixture::questions);
    private static final Endpoint QUESTION_ADMIN_SEARCH = new Endpoint("POST /questions/admin/search", "/questions/admin/search",
        f -> Map.of("title", f.token), Fixture::questions);
    private static final Endpoint BANK_SEARCH = new Endpoint("POST /question-banks/search", "/question-banks/search",
        f -> Map.of("title", f.token), Fixture::banks);
    private static final Endpoint BANK_ADMIN_SEARCH = new Endpoint("POST /question-banks/admin/search", "/question-banks/admin/search",
        f -> Map.of("title", f.token), Fixture::banks);
    private static final Endpoint REVIEW_SEARCH = new Endpoint("POST /question-reviews/search", "/question-reviews/search",
        f -> Map.of("reviewerId", String.valueOf(f.reviewerId)), Fixture::reviews);
    private static final Endpoint USER_SEARCH = new Endpoint("POST /user/search", "/user/search",
        f -> Map.of("userName", f.userToken), Fixture::users);
    private static final Endpoint USER_ADMIN_SEARCH = new Endpoint("POST /user/admin/search", "/user/admin/search",
        f -> Map.of("userName", f.userToken), Fixture::users);

    static Stream<Arguments> allEndpoints() {
        return Stream.of(QUESTION_SEARCH, QUESTION_ADMIN_SEARCH, BANK_SEARCH, BANK_ADMIN_SEARCH,
            REVIEW_SEARCH, USER_SEARCH, USER_ADMIN_SEARCH).map(Arguments::of);
    }

    // ========== 白名单内字段与方向：排序结果正确 ==========

    @Test
    void questionSearch_whitelistedFields_orderByDatabaseValues() throws Exception {
        Fixture fixture = new Fixture();
        for (Endpoint endpoint : List.of(QUESTION_SEARCH, QUESTION_ADMIN_SEARCH)) {
            assertSorted(fixture, endpoint, "viewNum", fixture.questions(), Comparator.comparing(Question::getViewNum), Question::getId);
            assertSorted(fixture, endpoint, "difficulty", fixture.questions(), Comparator.comparing(Question::getDifficulty), Question::getId);
            assertSorted(fixture, endpoint, "title", fixture.questions(), Comparator.comparing(Question::getTitle), Question::getId);
            assertSorted(fixture, endpoint, "id", fixture.questions(), Comparator.comparing(Question::getId), Question::getId);
        }
    }

    @Test
    void questionBankSearch_whitelistedFields_orderByDatabaseValues() throws Exception {
        Fixture fixture = new Fixture();
        for (Endpoint endpoint : List.of(BANK_SEARCH, BANK_ADMIN_SEARCH)) {
            assertSorted(fixture, endpoint, "questionCount", fixture.banks(), Comparator.comparing(bank -> relationCount(bank.getId())), QuestionBank::getId);
            assertSorted(fixture, endpoint, "title", fixture.banks(), Comparator.comparing(QuestionBank::getTitle), QuestionBank::getId);
            assertSorted(fixture, endpoint, "id", fixture.banks(), Comparator.comparing(QuestionBank::getId), QuestionBank::getId);
        }
    }

    @Test
    void reviewSearch_whitelistedFields_orderByDatabaseValues() throws Exception {
        Fixture fixture = new Fixture();
        assertSorted(fixture, REVIEW_SEARCH, "reviewTime", fixture.reviews(), Comparator.comparing(QuestionReview::getReviewTime), QuestionReview::getId);
        assertSorted(fixture, REVIEW_SEARCH, "reviewStatus", fixture.reviews(), Comparator.comparing(QuestionReview::getReviewStatus), QuestionReview::getId);
        assertSorted(fixture, REVIEW_SEARCH, "questionId", fixture.reviews(), Comparator.comparing(QuestionReview::getQuestionId), QuestionReview::getId);
        assertSorted(fixture, REVIEW_SEARCH, "id", fixture.reviews(), Comparator.comparing(QuestionReview::getId), QuestionReview::getId);
    }

    @Test
    void reviewSearch_withoutSortParams_keepsDefaultReviewTimeDesc() throws Exception {
        Fixture fixture = new Fixture();
        List<Long> expected = fixture.reviews().stream()
            .sorted(Comparator.comparing(QuestionReview::getReviewTime).reversed())
            .map(QuestionReview::getId).toList();

        JsonNode result = search(fixture.admin, REVIEW_SEARCH.path(), body(REVIEW_SEARCH.scope().apply(fixture), null, null));

        assertThat(ids(result)).isEqualTo(expected);
    }

    @Test
    void userSearch_whitelistedFields_orderByDatabaseValues() throws Exception {
        Fixture fixture = new Fixture();
        for (Endpoint endpoint : List.of(USER_SEARCH, USER_ADMIN_SEARCH)) {
            assertSorted(fixture, endpoint, "userName", fixture.users(), Comparator.comparing(User::getUserName), User::getId);
            assertSorted(fixture, endpoint, "id", fixture.users(), Comparator.comparing(User::getId), User::getId);
        }
    }

    // ========== 非法排序参数：400 且数据库未被修改 ==========

    @ParameterizedTest(name = "{0}")
    @MethodSource("allEndpoints")
    void unknownOrInjectedSortField_isRejectedWith400(Endpoint endpoint) throws Exception {
        Fixture fixture = new Fixture();
        List<?> before = endpoint.snapshot().apply(fixture);

        for (String field : BAD_FIELDS) {
            assertRejected(fixture, endpoint, field, "ascend");
            assertRejected(fixture, endpoint, field, "descend");
        }

        assertThat(endpoint.snapshot().apply(fixture)).isEqualTo(before);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("allEndpoints")
    void illegalSortOrder_isRejectedWith400(Endpoint endpoint) throws Exception {
        Fixture fixture = new Fixture();
        List<?> before = endpoint.snapshot().apply(fixture);

        for (String order : BAD_ORDERS) {
            assertRejected(fixture, endpoint, "id", order);
        }

        assertThat(endpoint.snapshot().apply(fixture)).isEqualTo(before);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("allEndpoints")
    void onlyOneOfSortFieldAndOrder_isRejectedWith400(Endpoint endpoint) throws Exception {
        Fixture fixture = new Fixture();
        List<?> before = endpoint.snapshot().apply(fixture);

        assertRejected(fixture, endpoint, "id", null);
        assertRejected(fixture, endpoint, null, "ascend");
        assertRejected(fixture, endpoint, "id", "");
        assertRejected(fixture, endpoint, "", "descend");

        assertThat(endpoint.snapshot().apply(fixture)).isEqualTo(before);
    }

    @Test
    void sensitiveColumnsAreNotSortable() throws Exception {
        Fixture fixture = new Fixture();
        List<Question> questionsBefore = fixture.questions();
        List<User> usersBefore = fixture.users();

        // 答案、正文不在题目白名单内：否则非会员可通过排序推断受限答案。
        assertRejected(fixture, QUESTION_SEARCH, "answer", "ascend");
        assertRejected(fixture, QUESTION_ADMIN_SEARCH, "content", "descend");
        // 密码、会员到期时间不在用户白名单内。
        assertRejected(fixture, USER_SEARCH, "userPassword", "ascend");
        assertRejected(fixture, USER_ADMIN_SEARCH, "vipExpireTime", "descend");
        // 审核接口不接受其他接口的字段。
        assertRejected(fixture, REVIEW_SEARCH, "viewNum", "ascend");

        assertThat(fixture.questions()).isEqualTo(questionsBefore);
        assertThat(fixture.users()).isEqualTo(usersBefore);
    }

    // ========== helpers ==========

    private int relationCount(Long bankId) {
        return jdbcTemplate.queryForObject(
            "select count(*) from question_bank_question where question_bank_id = ?", Integer.class, bankId);
    }

    /** 升序与降序各请求一次，期望顺序由数据库中实际的行/字段推出。 */
    private <E> void assertSorted(Fixture fixture, Endpoint endpoint, String field, List<E> rows,
                                  Comparator<E> comparator, Function<E, Long> idOf) throws Exception {
        List<E> before = new ArrayList<>(rows);
        List<Long> ascending = rows.stream().sorted(comparator).map(idOf).toList();
        List<Long> descending = rows.stream().sorted(comparator.reversed()).map(idOf).toList();

        JsonNode asc = search(fixture.admin, endpoint.path(), body(endpoint.scope().apply(fixture), field, "ascend"));
        JsonNode desc = search(fixture.admin, endpoint.path(), body(endpoint.scope().apply(fixture), field, "descend"));

        assertThat(ids(asc)).as("%s sort %s ascend", endpoint, field).isEqualTo(ascending);
        assertThat(ids(desc)).as("%s sort %s descend", endpoint, field).isEqualTo(descending);
        // 只读查询不影响数据库。
        assertThat(endpoint.snapshot().apply(fixture)).as("%s rows untouched", endpoint).isEqualTo(before);
    }

    /** 断言 HTTP 状态码与 {@code ApiResponse.code} 都是 400。 */
    private void assertRejected(Fixture fixture, Endpoint endpoint, String field, String order) throws Exception {
        mockMvc.perform(post(endpoint.path())
                .cookie(fixture.admin)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body(endpoint.scope().apply(fixture), field, order)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value(400));
    }

    private String body(Map<String, Object> scope, String sortField, String sortOrder) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>(scope);
        body.put("current", 1);
        body.put("pageSize", 20);
        if (sortField != null) {
            body.put("sortField", sortField);
        }
        if (sortOrder != null) {
            body.put("sortOrder", sortOrder);
        }
        return objectMapper.writeValueAsString(body);
    }

    /** 请求接口，断言 HTTP 200 与 {@code ApiResponse.code=200}，返回 {@code data}。 */
    private JsonNode search(Cookie cookie, String path, String body) throws Exception {
        MvcResult result = mockMvc.perform(post(path)
                .cookie(cookie)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200))
            .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).path("data");
    }

    private List<Long> ids(JsonNode page) {
        List<Long> ids = new ArrayList<>();
        page.path("records").forEach(record -> ids.add(record.path("id").asLong()));
        return ids;
    }

    private User insertUser(String prefix, UserRoleEnums role, String userName) {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        User user = new User();
        user.setUserAccount(prefix + "_" + suffix);
        user.setUserPassword(BCrypt.withDefaults().hashToString(CommonConstant.BCRYPT_ROUNDS, PASSWORD.toCharArray()));
        user.setUserRole(role.getCode());
        user.setUserName(userName);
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
