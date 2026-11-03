package com.coco8talk.dawnward.common.exception;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.coco8talk.dawnward.AbstractIntegrationTest;
import com.coco8talk.dawnward.interaction.internal.persistence.UserFavourite;
import com.coco8talk.dawnward.interaction.internal.persistence.UserFavouriteMapper;
import com.coco8talk.dawnward.interaction.internal.persistence.UserThumb;
import com.coco8talk.dawnward.interaction.internal.persistence.UserThumbMapper;
import com.coco8talk.dawnward.question.internal.persistence.Question;
import com.coco8talk.dawnward.question.internal.persistence.QuestionMapper;
import com.coco8talk.dawnward.user.internal.persistence.User;
import com.coco8talk.dawnward.user.internal.persistence.UserMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HTTP 状态码契约（ADR 0001）：HTTP 状态码等于 {@code ApiResponse.code}，响应体结构不变。
 *
 * <p>覆盖抛出异常的路径与直接返回失败 {@code ApiResponse} 的路径；错误响应同时断言 HTTP 状态码与 {@code ApiResponse.code}，
 * 并断言数据库最终状态。路径不带 {@code /api} 上下文。每个测试使用自造的唯一账号与标题，不清理共享数据库。
 */
@AutoConfigureMockMvc
class HttpStatusContractTest extends AbstractIntegrationTest {

    private static final int REVIEW_STATUS_APPROVED = 1;

    private static final String USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";

    private static final String SA_TOKEN_NAME = "dawnward";

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Autowired
    MockMvc mockMvc;

    @Autowired
    UserMapper userMapper;

    @Autowired
    QuestionMapper questionMapper;

    @Autowired
    UserThumbMapper userThumbMapper;

    @Autowired
    UserFavouriteMapper userFavouriteMapper;

    @Test
    void notLoggedIn_returns401WithCode401() throws Exception {
        mockMvc.perform(get("/user/me"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value(401));
    }

    @Test
    void normalUserCallingAdminEndpoint_returns403WithCode403_andCreatesNoUser() throws Exception {
        Cookie cookie = registerAndLogin(uniqueAccount());
        String targetAccount = uniqueAccount();

        mockMvc.perform(post("/user/admin")
                .cookie(cookie)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"userAccount":"%s","userPassword":"Passw0rd!","userRole":1}
                    """.formatted(targetAccount)))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value(403));

        assertThat(countUsers(targetAccount)).isZero();
    }

    @Test
    void businessException_returns400WithCode400() throws Exception {
        mockMvc.perform(get("/questions/0"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value(400));
    }

    @Test
    void invalidRegisterBody_returns400WithCode400_andCreatesNoUser() throws Exception {
        String account = uniqueAccount();

        // 缺少 userPassword / checkPassword，触发 @Valid 校验失败
        mockMvc.perform(post("/user/register")
                .header(HttpHeaders.USER_AGENT, USER_AGENT)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"userAccount\":\"" + account + "\"}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value(400));

        assertThat(countUsers(account)).isZero();
    }

    @Test
    void unreadableRegisterBody_returns400WithCode400_andCreatesNoUser() throws Exception {
        String account = uniqueAccount();

        mockMvc.perform(post("/user/register")
                .header(HttpHeaders.USER_AGENT, USER_AGENT)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"userAccount\":\"" + account + "\","))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value(400));

        assertThat(countUsers(account)).isZero();
    }

    @Test
    void queryUserPage_whenNoUserMatches_returnsFailureInsteadOfEmptySuccess() throws Exception {
        String userName = "no_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);

        mockMvc.perform(post("/user/search")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"userName":"%s","current":1,"pageSize":10}
                    """.formatted(userName)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value(400));

        assertThat(userMapper.selectCount(new LambdaQueryWrapper<User>().eq(User::getUserName, userName))).isZero();
    }

    @Test
    void missingQuestion_returns404WithCode404() throws Exception {
        mockMvc.perform(get("/questions/{id}", "9" + System.nanoTime()))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value(404));
    }

    @Test
    void unknownPath_returns404WithCode404() throws Exception {
        mockMvc.perform(get("/no-such-path-" + UUID.randomUUID()))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value(404));
    }

    @Test
    void unsupportedMethod_returns405WithCode405() throws Exception {
        mockMvc.perform(delete("/user/register"))
            .andExpect(status().isMethodNotAllowed())
            .andExpect(jsonPath("$.code").value(405));
    }

    @Test
    void thumbTwice_secondReturns409WithCode409_andKeepsSingleRowAndCount() throws Exception {
        Cookie cookie = registerAndLogin(uniqueAccount());
        Long questionId = seedApprovedQuestion();
        Long userId = currentUserId(cookie);

        mockMvc.perform(post("/thumbs/questions/{id}", questionId.toString()).cookie(cookie))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200));
        mockMvc.perform(post("/thumbs/questions/{id}", questionId.toString()).cookie(cookie))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value(409));

        assertThat(userThumbMapper.selectCount(new LambdaQueryWrapper<UserThumb>()
            .eq(UserThumb::getUserId, userId).eq(UserThumb::getQuestionId, questionId))).isEqualTo(1L);
        assertThat(questionMapper.selectById(questionId).getThumbNum()).isEqualTo(1);
    }

    @Test
    void favouriteTwice_secondReturns409WithCode409_andKeepsSingleRowAndCount() throws Exception {
        Cookie cookie = registerAndLogin(uniqueAccount());
        Long questionId = seedApprovedQuestion();
        Long userId = currentUserId(cookie);

        mockMvc.perform(post("/favourites/questions/{id}", questionId.toString()).cookie(cookie))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200));
        mockMvc.perform(post("/favourites/questions/{id}", questionId.toString()).cookie(cookie))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value(409));

        assertThat(userFavouriteMapper.selectCount(new LambdaQueryWrapper<UserFavourite>()
            .eq(UserFavourite::getUserId, userId).eq(UserFavourite::getQuestionId, questionId))).isEqualTo(1L);
        assertThat(questionMapper.selectById(questionId).getFavourNum()).isEqualTo(1);
    }

    @Test
    void editSelf_returns200WithBody_andUpdatesUserName() throws Exception {
        String account = uniqueAccount();
        Cookie cookie = registerAndLogin(account);
        String newName = "n" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);

        mockMvc.perform(put("/user/me")
                .cookie(cookie)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"userName\":\"" + newName + "\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200))
            .andExpect(jsonPath("$.message").exists());

        User user = userMapper.selectOne(new LambdaQueryWrapper<User>().eq(User::getUserAccount, account));
        assertThat(user.getUserName()).isEqualTo(newName);
    }

    private long countUsers(String account) {
        return userMapper.selectCount(new LambdaQueryWrapper<User>().eq(User::getUserAccount, account));
    }

    private Long currentUserId(Cookie cookie) throws Exception {
        MvcResult result = mockMvc.perform(get("/user/me").cookie(cookie))
            .andExpect(status().isOk())
            .andReturn();
        return MAPPER.readTree(result.getResponse().getContentAsString()).path("data").path("id").asLong();
    }

    private static String uniqueAccount() {
        return "hs_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }

    private Cookie registerAndLogin(String account) throws Exception {
        mockMvc.perform(post("/user/register")
                .header(HttpHeaders.USER_AGENT, USER_AGENT)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"userAccount":"%s","userPassword":"Passw0rd!","checkPassword":"Passw0rd!"}
                    """.formatted(account)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200));
        MvcResult login = mockMvc.perform(post("/user/login")
                .header(HttpHeaders.USER_AGENT, USER_AGENT)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"userAccount":"%s","userPassword":"Passw0rd!"}
                    """.formatted(account)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200))
            .andReturn();
        Cookie cookie = login.getResponse().getCookie(SA_TOKEN_NAME);
        assertThat(cookie).as("login must set the Sa-Token session cookie").isNotNull();
        return cookie;
    }

    private Long seedApprovedQuestion() {
        Question question = new Question();
        question.setTitle("http-status-" + UUID.randomUUID());
        question.setContent("content");
        question.setAnswer("answer");
        question.setCreateUserId(1L);
        question.setTags(List.of("http-status"));
        question.setDifficulty(1);
        question.setViewNum(0);
        question.setThumbNum(0);
        question.setFavourNum(0);
        question.setNeedVip(0);
        question.setReviewStatus(REVIEW_STATUS_APPROVED);
        questionMapper.insert(question);
        return question.getId();
    }
}
