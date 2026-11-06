package com.coco8talk.dawnward.question;

import at.favre.lib.crypto.bcrypt.BCrypt;
import com.coco8talk.dawnward.AbstractIntegrationTest;
import com.coco8talk.dawnward.auth.api.UserRoleEnums;
import com.coco8talk.dawnward.common.constant.CommonConstant;
import com.coco8talk.dawnward.user.mapper.UserMapper;
import com.coco8talk.dawnward.user.model.entity.User;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 编辑题目与题库时标题唯一：改成其他存活记录的标题返回 400，提示与创建时一致；
 * 保留自身标题、使用已删除记录的标题不被拒绝。路径不带 {@code /api} 上下文。
 */
@AutoConfigureMockMvc
class EditTitleUniquenessTest extends AbstractIntegrationTest {

    private static final String USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";
    private static final String PASSWORD = "Passw0rd123";
    private static final String QUESTION_TITLE_EXISTS = "该题目标题已存在，请更换后重试";
    private static final String BANK_TITLE_EXISTS = "该题库标题已存在，请更换后重试";

    @Autowired
    MockMvc mockMvc;
    @Autowired
    ObjectMapper objectMapper;
    @Autowired
    UserMapper userMapper;

    private final String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
    private Cookie authorCookie;
    private Cookie adminCookie;

    @BeforeEach
    void loginUsers() throws Exception {
        authorCookie = login(insertUser("aut", UserRoleEnums.NORMAL));
        adminCookie = login(insertUser("adm", UserRoleEnums.ADMIN));
    }

    @Test
    void userEditsQuestionToAnotherQuestionsTitle_returns400() throws Exception {
        String takenTitle = "taken-" + suffix;
        createQuestion(authorCookie, takenTitle);
        long own = createQuestion(authorCookie, "own-" + suffix);

        editQuestion("/questions", authorCookie, own, takenTitle)
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value(400))
            .andExpect(jsonPath("$.message").value(QUESTION_TITLE_EXISTS));
    }

    @Test
    void adminEditsQuestionToAnotherQuestionsTitle_returns400() throws Exception {
        String takenTitle = "taken-" + suffix;
        createQuestion(authorCookie, takenTitle);
        long target = createQuestion(authorCookie, "target-" + suffix);

        editQuestion("/questions/admin", adminCookie, target, takenTitle)
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value(400))
            .andExpect(jsonPath("$.message").value(QUESTION_TITLE_EXISTS));
    }

    @Test
    void editQuestionKeepingItsOwnTitle_isAccepted() throws Exception {
        String title = "keep-" + suffix;
        long id = createQuestion(authorCookie, title);

        editQuestion("/questions", authorCookie, id, title)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200));
        editQuestion("/questions/admin", adminCookie, id, title)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200));
    }

    @Test
    void editQuestionToTitleOfDeletedQuestion_isAccepted() throws Exception {
        String freedTitle = "freed-" + suffix;
        long deleted = createQuestion(authorCookie, freedTitle);
        mockMvc.perform(delete("/questions/admin")
                .cookie(adminCookie).header(HttpHeaders.USER_AGENT, USER_AGENT)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"id\":\"%d\"}".formatted(deleted)))
            .andExpect(status().isOk());
        long id = createQuestion(authorCookie, "renamed-" + suffix);

        editQuestion("/questions", authorCookie, id, freedTitle)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200));
    }

    @Test
    void adminEditsBankToAnotherBanksTitle_returns400() throws Exception {
        String takenTitle = "taken-" + suffix;
        createBank(takenTitle);
        long target = createBank("target-" + suffix);

        editBank(target, takenTitle)
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value(400))
            .andExpect(jsonPath("$.message").value(BANK_TITLE_EXISTS));
    }

    @Test
    void editBankKeepingItsOwnTitle_isAccepted() throws Exception {
        String title = "keep-" + suffix;
        long id = createBank(title);

        editBank(id, title)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200));
    }

    private ResultActions editQuestion(String path, Cookie cookie, long id, String title) throws Exception {
        return mockMvc.perform(put(path)
            .cookie(cookie).header(HttpHeaders.USER_AGENT, USER_AGENT)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"id\":\"%d\",\"title\":\"%s\",\"content\":\"edited\"}".formatted(id, title)));
    }

    private ResultActions editBank(long id, String title) throws Exception {
        return mockMvc.perform(put("/question-banks/admin")
            .cookie(adminCookie).header(HttpHeaders.USER_AGENT, USER_AGENT)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"id\":\"%d\",\"title\":\"%s\",\"description\":\"edited\"}".formatted(id, title)));
    }

    private long createQuestion(Cookie cookie, String title) throws Exception {
        return createdId(mockMvc.perform(post("/questions")
            .cookie(cookie).header(HttpHeaders.USER_AGENT, USER_AGENT)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"title\":\"%s\",\"content\":\"content\",\"answer\":\"answer\",\"difficulty\":1}"
                .formatted(title))).andReturn());
    }

    private long createBank(String title) throws Exception {
        return createdId(mockMvc.perform(post("/question-banks/admin")
            .cookie(adminCookie).header(HttpHeaders.USER_AGENT, USER_AGENT)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"title\":\"%s\",\"description\":\"description\"}".formatted(title))).andReturn());
    }

    private long createdId(MvcResult result) throws Exception {
        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        assertThat(body.get("code").asInt()).as(body.toString()).isEqualTo(200);
        return body.get("data").asLong();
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
