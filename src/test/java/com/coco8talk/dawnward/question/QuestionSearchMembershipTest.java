package com.coco8talk.dawnward.question;

import at.favre.lib.crypto.bcrypt.BCrypt;
import com.coco8talk.dawnward.AbstractIntegrationTest;
import com.coco8talk.dawnward.auth.api.UserRoleEnums;
import com.coco8talk.dawnward.question.internal.persistence.Question;
import com.coco8talk.dawnward.question.internal.persistence.QuestionMapper;
import com.coco8talk.dawnward.common.constant.CommonConstant;
import com.coco8talk.dawnward.user.internal.persistence.User;
import com.coco8talk.dawnward.user.internal.persistence.UserMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 非有效会员搜索不使用答案字段：全程走 HTTP，并用 mapper 断言数据库最终状态。
 *
 * <p>注入的固定 {@link Clock} 比真实时间晚一年，所以“真实时间下仍有效、固定时钟下已过期”的会员到期时间
 * 只有在判断确实使用 {@code Clock} 时才会被当作非有效会员。每个用例使用唯一 token，避免共享库中其他数据干扰。
 */
@AutoConfigureMockMvc
class QuestionSearchMembershipTest extends AbstractIntegrationTest {

    private static final String USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";
    private static final String SA_TOKEN_NAME = "dawnward";
    private static final String PASSWORD = "Passw0rd123";
    private static final String MASKED_ANSWER = "该题目答案仅VIP用户可见";

    /** 固定“现在”，秒级精度，避免 MySQL DATETIME 的小数秒舍入影响精确断言。 */
    private static final Instant FIXED_INSTANT = Instant.now().plus(365, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
    private static final LocalDateTime FIXED_NOW = LocalDateTime.ofInstant(FIXED_INSTANT, ZoneOffset.UTC);

    @TestConfiguration
    static class FixedClockConfig {
        @Bean
        @Primary
        Clock fixedClock() {
            return Clock.fixed(FIXED_INSTANT, ZoneOffset.UTC);
        }
    }

    @Autowired
    MockMvc mockMvc;
    @Autowired
    ObjectMapper objectMapper;
    @Autowired
    UserMapper userMapper;
    @Autowired
    QuestionMapper questionMapper;

    private record Seeded(Question question, String titleToken, String contentToken, String answerToken) {
        Long id() {
            return question.getId();
        }

        String fullAnswer() {
            return question.getAnswer();
        }
    }

    @Test
    void nonMember_answerOnlyKeyword_behavesAsIfQuestionAbsent() throws Exception {
        Seeded seeded = seedMemberOnlyQuestion();
        Cookie expired = login(insertUser("exp", UserRoleEnums.NORMAL, FIXED_NOW.minusDays(180)));
        // 到期时间在真实时间之后（真实时钟下有效），但早于固定时钟的现在（已过期）。
        assertThat(Instant.now()).isBefore(FIXED_INSTANT.minus(180, ChronoUnit.DAYS));

        JsonNode answerOnly = search(expired, searchBody("searchText", seeded.answerToken()));
        JsonNode absent = search(expired, searchBody("searchText", "absent-" + UUID.randomUUID()));

        assertThat(answerOnly.path("total").asLong()).isZero();
        assertThat(ids(answerOnly)).doesNotContain(seeded.id().toString()).isEqualTo(ids(absent));
        assertThat(answerOnly.path("total").asLong()).isEqualTo(absent.path("total").asLong());
        assertQuestionUntouched(seeded);
    }

    @Test
    void anonymousAndBannedUser_answerOnlyKeyword_findsNothing() throws Exception {
        Seeded seeded = seedMemberOnlyQuestion();
        Cookie banned = login(insertUser("ban", UserRoleEnums.BAN, FIXED_NOW.plusDays(10)));

        JsonNode asAnonymous = search(null, searchBody("searchText", seeded.answerToken()));
        JsonNode asBanned = search(banned, searchBody("searchText", seeded.answerToken()));

        assertThat(asAnonymous.path("total").asLong()).isZero();
        assertThat(asBanned.path("total").asLong()).isZero();
        assertQuestionUntouched(seeded);
    }

    @Test
    void validMember_answerOnlyKeyword_findsQuestionWithFullAnswer() throws Exception {
        Seeded seeded = seedMemberOnlyQuestion();
        Cookie member = login(insertUser("vip", UserRoleEnums.NORMAL, FIXED_NOW.plusDays(10)));

        JsonNode result = search(member, searchBody("searchText", seeded.answerToken()));

        assertThat(result.path("total").asLong()).isEqualTo(1);
        assertThat(result.path("records").get(0).path("id").asText()).isEqualTo(seeded.id().toString());
        assertThat(result.path("records").get(0).path("answer").asText()).isEqualTo(seeded.fullAnswer());
        assertQuestionUntouched(seeded);
    }

    @Test
    void admin_answerOnlyKeyword_findsQuestionOnBothSearchEndpoints() throws Exception {
        Seeded seeded = seedMemberOnlyQuestion();
        Cookie admin = login(insertUser("adm", UserRoleEnums.ADMIN, null));

        JsonNode userSearch = search(admin, searchBody("searchText", seeded.answerToken()));
        JsonNode adminSearch = search(admin, "/questions/admin/search", searchBody("searchText", seeded.answerToken()));
        JsonNode adminAnswerFilter = search(admin, "/questions/admin/search", searchBody("answer", seeded.answerToken()));

        for (JsonNode result : List.of(userSearch, adminSearch, adminAnswerFilter)) {
            assertThat(result.path("total").asLong()).isEqualTo(1);
            assertThat(result.path("records").get(0).path("id").asText()).isEqualTo(seeded.id().toString());
            assertThat(result.path("records").get(0).path("answer").asText()).isEqualTo(seeded.fullAnswer());
        }
        assertQuestionUntouched(seeded);
    }

    @Test
    void searchAuthorizationReadsDatabase_notSessionRole() throws Exception {
        Seeded seeded = seedMemberOnlyQuestion();
        User user = insertUser("pro", UserRoleEnums.NORMAL, null);
        Cookie cookie = login(user);
        assertThat(search(cookie, searchBody("searchText", seeded.answerToken())).path("total").asLong()).isZero();

        setRole(user.getId(), UserRoleEnums.ADMIN);
        JsonNode promoted = search(cookie, searchBody("searchText", seeded.answerToken()));
        assertThat(promoted.path("total").asLong()).isEqualTo(1);
        assertThat(promoted.path("records").get(0).path("answer").asText()).isEqualTo(seeded.fullAnswer());

        setRole(user.getId(), UserRoleEnums.BAN);
        assertThat(search(cookie, searchBody("searchText", seeded.answerToken())).path("total").asLong()).isZero();
        assertQuestionUntouched(seeded);
    }

    @Test
    void nonMember_answerFilterParameter_isIgnored() throws Exception {
        Seeded seeded = seedMemberOnlyQuestion();
        Cookie expired = login(insertUser("exp", UserRoleEnums.NORMAL, FIXED_NOW.minusDays(180)));
        // 用标题限定范围，避免其他数据让结果集过大。
        String title = seeded.titleToken();

        JsonNode withRealWord = search(expired, searchBody("title", title, "answer", seeded.answerToken()));
        JsonNode withMissingWord = search(expired, searchBody("title", title, "answer", "absent-" + UUID.randomUUID()));

        assertThat(withRealWord.path("total").asLong()).isEqualTo(1);
        assertThat(withMissingWord.path("total").asLong()).isEqualTo(withRealWord.path("total").asLong());
        assertThat(ids(withMissingWord)).isEqualTo(ids(withRealWord)).containsExactly(seeded.id().toString());
        assertThat(withRealWord.path("records").get(0).path("answer").asText()).isEqualTo(MASKED_ANSWER);
        assertThat(withMissingWord.path("records").get(0).path("answer").asText()).isEqualTo(MASKED_ANSWER);
        assertQuestionUntouched(seeded);
    }

    @Test
    void nonMember_titleOrContentSearch_stillFindsMemberOnlyQuestionWithMaskedAnswer() throws Exception {
        Seeded seeded = seedMemberOnlyQuestion();
        Cookie expired = login(insertUser("exp", UserRoleEnums.NORMAL, FIXED_NOW.minusDays(180)));

        List<String> bodies = List.of(
            searchBody("searchText", seeded.titleToken()),
            searchBody("searchText", seeded.contentToken()),
            searchBody("title", seeded.titleToken()),
            searchBody("content", seeded.contentToken()));
        for (String body : bodies) {
            JsonNode result = search(expired, body);
            assertThat(result.path("total").asLong()).as(body).isEqualTo(1);
            assertThat(result.path("records").get(0).path("id").asText()).as(body).isEqualTo(seeded.id().toString());
            assertThat(result.path("records").get(0).path("answer").asText()).as(body).isEqualTo(MASKED_ANSWER);
        }
        assertQuestionUntouched(seeded);
    }

    // ========== helpers ==========

    private void assertQuestionUntouched(Seeded seeded) {
        Question stored = questionMapper.selectById(seeded.id());
        assertThat(stored).isNotNull();
        assertThat(stored.getAnswer()).isEqualTo(seeded.fullAnswer());
        assertThat(stored.getNeedVip()).isEqualTo(1);
        assertThat(stored.getReviewStatus()).isEqualTo(1);
    }

    private String searchBody(String... fieldsAndValues) {
        StringBuilder body = new StringBuilder("{\"current\":1,\"pageSize\":20");
        for (int i = 0; i < fieldsAndValues.length; i += 2) {
            body.append(",\"").append(fieldsAndValues[i]).append("\":\"").append(fieldsAndValues[i + 1]).append('"');
        }
        return body.append('}').toString();
    }

    private JsonNode search(Cookie cookie, String body) throws Exception {
        return search(cookie, "/questions/search", body);
    }

    /** 请求搜索接口，断言 HTTP 200 与 {@code ApiResponse.code=200}，返回 {@code data}。 */
    private JsonNode search(Cookie cookie, String path, String body) throws Exception {
        var request = post(path).contentType(MediaType.APPLICATION_JSON).content(body);
        if (cookie != null) {
            request.cookie(cookie);
        }
        MvcResult result = mockMvc.perform(request)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200))
            .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).path("data");
    }

    private List<String> ids(JsonNode page) {
        List<String> ids = new ArrayList<>();
        page.path("records").forEach(record -> ids.add(record.path("id").asText()));
        return ids;
    }

    private Seeded seedMemberOnlyQuestion() {
        String token = UUID.randomUUID().toString().replace("-", "");
        Seeded seeded = new Seeded(new Question(), "ttl" + token, "cnt" + token, "ans" + token);
        Question question = seeded.question();
        question.setTitle("title " + seeded.titleToken());
        question.setContent("content " + seeded.contentToken());
        question.setAnswer("answer " + seeded.answerToken());
        question.setCreateUserId(1L);
        question.setTags(List.of("search-membership"));
        question.setDifficulty(1);
        question.setViewNum(0);
        question.setThumbNum(0);
        question.setFavourNum(0);
        question.setNeedVip(1);
        question.setReviewStatus(1);
        questionMapper.insert(question);
        return seeded;
    }

    private User insertUser(String prefix, UserRoleEnums role, LocalDateTime vipExpireTime) {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        User user = new User();
        user.setUserAccount(prefix + "_" + suffix);
        user.setUserPassword(BCrypt.withDefaults().hashToString(CommonConstant.BCRYPT_ROUNDS, PASSWORD.toCharArray()));
        user.setUserRole(role.getCode());
        user.setUserName(prefix + " " + suffix);
        user.setVipExpireTime(vipExpireTime);
        userMapper.insert(user);
        return user;
    }

    private void setRole(long userId, UserRoleEnums role) {
        User update = new User();
        update.setId(userId);
        update.setUserRole(role.getCode());
        userMapper.updateById(update);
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
