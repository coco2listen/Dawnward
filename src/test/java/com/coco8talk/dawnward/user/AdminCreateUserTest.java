package com.coco8talk.dawnward.user;

import at.favre.lib.crypto.bcrypt.BCrypt;
import com.coco8talk.dawnward.AbstractIntegrationTest;
import com.coco8talk.dawnward.auth.api.UserRoleEnums;
import com.coco8talk.dawnward.common.constant.CommonConstant;
import com.coco8talk.dawnward.user.internal.persistence.User;
import com.coco8talk.dawnward.user.internal.persistence.UserMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

/**
 * Ticket 01: an admin must supply the initial password when creating a user, and the new
 * account signs in with that password instead of a fixed default.
 */
@AutoConfigureMockMvc
class AdminCreateUserTest extends AbstractIntegrationTest {

    private static final String USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";
    private static final String TOKEN_NAME = "dawnward";

    @Autowired
    MockMvc mockMvc;

    @Autowired
    UserMapper userMapper;

    @Test
    void adminCreatesUser_withInitialPassword_thenUserLogsInWithIt() throws Exception {
        String adminAccount = "admin_t01";
        String adminPassword = "AdminPass123";
        User admin = new User();
        admin.setUserAccount(adminAccount);
        admin.setUserPassword(BCrypt.withDefaults().hashToString(CommonConstant.BCRYPT_ROUNDS, adminPassword.toCharArray()));
        admin.setUserRole(UserRoleEnums.ADMIN.getCode());
        userMapper.insert(admin);

        Cookie adminCookie = login(adminAccount, adminPassword);

        String newAccount = "created_t01";
        String initialPassword = "InitPass123";
        mockMvc.perform(post("/user/admin")
                .cookie(adminCookie)
                .header(HttpHeaders.USER_AGENT, USER_AGENT)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"userAccount":"%s","userPassword":"%s","userName":"Created By Admin"}
                    """.formatted(newAccount, initialPassword)))
            .andExpect(jsonPath("$.code").value(200))
            .andExpect(jsonPath("$.data").exists());

        login(newAccount, initialPassword);
    }

    /** Logs in over HTTP and returns the Sa-Token session cookie set by the login response. */
    private Cookie login(String account, String password) throws Exception {
        String body = """
            {"userAccount":"%s","userPassword":"%s"}
            """.formatted(account, password);
        MvcResult result = mockMvc.perform(post("/user/login")
                .header(HttpHeaders.USER_AGENT, USER_AGENT)
                .contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(jsonPath("$.code").value(200))
            .andReturn();
        Cookie cookie = result.getResponse().getCookie(TOKEN_NAME);
        assertNotNull(cookie, "login must set the Sa-Token session cookie");
        return cookie;
    }
}
