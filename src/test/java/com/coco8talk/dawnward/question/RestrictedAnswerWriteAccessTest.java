package com.coco8talk.dawnward.question;

import at.favre.lib.crypto.bcrypt.BCrypt;
import com.coco8talk.dawnward.AbstractIntegrationTest;
import com.coco8talk.dawnward.auth.api.UserRoleEnums;
import com.coco8talk.dawnward.common.constant.CommonConstant;
import com.coco8talk.dawnward.question.mapper.QuestionMapper;
import com.coco8talk.dawnward.user.mapper.UserMapper;
import com.coco8talk.dawnward.user.model.entity.User;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
class RestrictedAnswerWriteAccessTest extends AbstractIntegrationTest {

    private static final String USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";
    private static final String PASSWORD = "Passw0rd123";
    private static final String FULL_ANSWER = "full answer";
    private static final String MASKED_ANSWER = "该题目答案仅VIP用户可见";

    @Autowired
    MockMvc mockMvc;
    @Autowired
    ObjectMapper objectMapper;
    @Autowired
    UserMapper userMapper;
    @Autowired
    TransactionTemplate transactionTemplate;

    @MockitoSpyBean
    QuestionMapper questionMapper;

    @Test
    void adminCreatesRestrictedAnswer_onlyValidMemberAndAdminSeeFullAnswer() throws Exception {
        Cookie admin = loginAs(UserRoleEnums.ADMIN, null);
        Cookie normal = loginAs(UserRoleEnums.NORMAL, null);
        Cookie member = loginAs(UserRoleEnums.NORMAL, LocalDateTime.now().plusDays(30));

        long id = createQuestion("/questions/admin", admin, needVipField(1));

        assertAnswer(normal, id, 1, MASKED_ANSWER);
        assertAnswer(member, id, 1, FULL_ANSWER);
        assertAnswer(admin, id, 1, FULL_ANSWER);

        long defaultQuestion = createQuestion("/questions/admin", admin, "");
        assertAnswer(normal, defaultQuestion, 0, FULL_ANSWER);
        assertAnswer(member, defaultQuestion, 0, FULL_ANSWER);
        assertAnswer(admin, defaultQuestion, 0, FULL_ANSWER);
    }

    @Test
    void adminEditsAccess_warmDetailReflectsNewAccessAndOmittedFlagKeepsIt() throws Exception {
        Cookie admin = loginAs(UserRoleEnums.ADMIN, null);
        Cookie normal = loginAs(UserRoleEnums.NORMAL, null);
        long id = createQuestion("/questions/admin", admin, needVipField(0));
        assertAnswer(normal, id, 0, FULL_ANSWER);

        editQuestion("/questions/admin", admin, id, "now restricted", needVipField(1))
            .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
        assertAnswer(normal, id, 1, MASKED_ANSWER);

        editQuestion("/questions/admin", admin, id, "still restricted", "")
            .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
        assertAnswer(normal, id, 1, MASKED_ANSWER)
            .andExpect(jsonPath("$.data.content").value("still restricted"));

        editQuestion("/questions/admin", admin, id, "now free", needVipField(0))
            .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
        assertAnswer(normal, id, 0, FULL_ANSWER);
    }

    @Test
    void userCreatesAndEditsQuestion_cannotChangeAnswerAccess() throws Exception {
        Cookie admin = loginAs(UserRoleEnums.ADMIN, null);
        Cookie owner = loginAs(UserRoleEnums.NORMAL, null);
        long id = createQuestion("/questions", owner, needVipField(1));
        approveQuestion(admin, id);
        assertAnswer(owner, id, 0, FULL_ANSWER);

        editQuestion("/questions", owner, id, "attempt to restrict", needVipField(1))
            .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
        approveQuestion(admin, id);
        assertAnswer(owner, id, 0, FULL_ANSWER);

        editQuestion("/questions/admin", admin, id, "restricted by admin", needVipField(1))
            .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
        assertAnswer(owner, id, 1, MASKED_ANSWER);

        editQuestion("/questions", owner, id, "attempt to remove restriction", needVipField(0))
            .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
        approveQuestion(admin, id);
        assertAnswer(owner, id, 1, MASKED_ANSWER);
    }

    @Test
    void adminEditFailsAfterUpdate_contentAccessAndWarmCacheSurvive() throws Exception {
        Cookie admin = loginAs(UserRoleEnums.ADMIN, null);
        Cookie normal = loginAs(UserRoleEnums.NORMAL, null);
        long id = createQuestion("/questions/admin", admin, needVipField(0));
        assertAnswer(normal, id, 0, FULL_ANSWER);

        // MyBatis Mapper 是接口代理，通过原始代理执行 SQL，再注入故障。
        var mapperDelegate = mockingDetails(questionMapper).getMockCreationSettings().getDefaultAnswer();
        doAnswer(invocation -> {
            assertThat((Integer) mapperDelegate.answer(invocation)).isEqualTo(1);
            throw new IllegalStateException("fail after updating the question");
        }).when(questionMapper).update(argThat(question -> question != null && question.getId() == id), any());

        editQuestion("/questions/admin", admin, id, "failed edit", needVipField(1))
            .andExpect(status().isInternalServerError())
            .andExpect(jsonPath("$.code").value(500));

        assertOriginalQuestionSurvives(admin, normal, id);
    }

    @Test
    void outerTransactionRollsBackAdminEdit_contentAccessAndWarmCacheSurvive() throws Exception {
        Cookie admin = loginAs(UserRoleEnums.ADMIN, null);
        Cookie normal = loginAs(UserRoleEnums.NORMAL, null);
        long id = createQuestion("/questions/admin", admin, needVipField(0));
        assertAnswer(normal, id, 0, FULL_ANSWER);

        transactionTemplate.executeWithoutResult(transaction -> {
            try {
                editQuestion("/questions/admin", admin, id, "rolled back edit", needVipField(1))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200));
            } catch (Exception e) {
                throw new AssertionError(e);
            }
            transaction.setRollbackOnly();
        });

        assertOriginalQuestionSurvives(admin, normal, id);
    }

    @ParameterizedTest
    @ValueSource(strings = {"-1", "2", "1.5", "\"1\""})
    void createAndEditRejectInvalidAccess(String jsonValue) throws Exception {
        Cookie admin = loginAs(UserRoleEnums.ADMIN, null);
        long id = createQuestion("/questions/admin", admin, "");
        String invalidNeedVip = ",\"needVip\":" + jsonValue;

        submitQuestion("/questions/admin", admin, invalidNeedVip)
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value(400));
        editQuestion("/questions/admin", admin, id, "invalid edit", invalidNeedVip)
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value(400));
        assertAnswer(admin, id, 0, FULL_ANSWER)
            .andExpect(jsonPath("$.data.content").value("original content"));
    }

    private void assertOriginalQuestionSurvives(Cookie admin, Cookie normal, long id) throws Exception {
        JsonNode persistedQuestion = adminRow(admin, id);
        assertThat(persistedQuestion.get("content").asText()).isEqualTo("original content");
        assertThat(persistedQuestion.get("needVip").asInt()).isZero();

        clearInvocations(questionMapper);
        assertAnswer(normal, id, 0, FULL_ANSWER)
            .andExpect(jsonPath("$.data.content").value("original content"));
        verify(questionMapper, never()).selectById(id);
    }

    private long createQuestion(String path, Cookie cookie, String needVipField) throws Exception {
        MvcResult result = submitQuestion(path, cookie, needVipField)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200))
            .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("data").asLong();
    }

    private ResultActions submitQuestion(String path, Cookie cookie, String needVipField) throws Exception {
        return mockMvc.perform(post(path).cookie(cookie).header(HttpHeaders.USER_AGENT, USER_AGENT)
            .contentType(MediaType.APPLICATION_JSON)
            .content("""
                {"title":"restricted-answer-%s","content":"original content","answer":"%s","difficulty":1%s}
                """.formatted(UUID.randomUUID(), FULL_ANSWER, needVipField)));
    }

    private ResultActions editQuestion(String path, Cookie cookie, long id, String content, String needVipField)
        throws Exception {
        return mockMvc.perform(put(path).cookie(cookie).header(HttpHeaders.USER_AGENT, USER_AGENT)
            .contentType(MediaType.APPLICATION_JSON)
            .content("""
                {"id":"%d","content":"%s"%s}
                """.formatted(id, content, needVipField)));
    }

    private void approveQuestion(Cookie admin, long id) throws Exception {
        int version = adminRow(admin, id).get("version").asInt();
        mockMvc.perform(post("/question-reviews").cookie(admin).header(HttpHeaders.USER_AGENT, USER_AGENT)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"questionId":"%d","version":%d,"reviewStatus":1,"reviewMessage":"approve"}
                    """.formatted(id, version)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200));
    }

    private JsonNode adminRow(Cookie admin, long id) throws Exception {
        MvcResult result = mockMvc.perform(post("/questions/admin/search").cookie(admin)
                .header(HttpHeaders.USER_AGENT, USER_AGENT).contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"id":"%d","current":1,"pageSize":10}
                    """.formatted(id)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200))
            .andExpect(jsonPath("$.data.records.length()").value(1))
            .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).at("/data/records/0");
    }

    private static String needVipField(int needVip) {
        return ",\"needVip\":" + needVip;
    }

    private ResultActions assertAnswer(Cookie cookie, long id, int needVip, String answer) throws Exception {
        return mockMvc.perform(get("/questions/{id}", id).cookie(cookie).header(HttpHeaders.USER_AGENT, USER_AGENT))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200))
            .andExpect(jsonPath("$.data.needVip").value(needVip))
            .andExpect(jsonPath("$.data.answer").value(answer));
    }

    private Cookie loginAs(UserRoleEnums role, LocalDateTime expireTime) throws Exception {
        String account = "ans_" + UUID.randomUUID().toString().substring(0, 8);
        User user = new User();
        user.setUserAccount(account);
        user.setUserName(account);
        user.setUserPassword(BCrypt.withDefaults().hashToString(CommonConstant.BCRYPT_ROUNDS, PASSWORD.toCharArray()));
        user.setUserRole(role.getCode());
        user.setVipExpireTime(expireTime);
        userMapper.insert(user);

        Cookie cookie = mockMvc.perform(post("/user/login").header(HttpHeaders.USER_AGENT, USER_AGENT)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"userAccount":"%s","userPassword":"%s"}
                    """.formatted(account, PASSWORD)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200))
            .andReturn().getResponse().getCookie("dawnward");
        assertThat(cookie).isNotNull();
        return cookie;
    }
}
