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

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * An admin editing a user only writes the fields that actually changed: unchanged or omitted
 * fields keep their stored value and never cancel or clobber the rest of the update.
 */
@AutoConfigureMockMvc
class AdminEditUserTest extends AbstractIntegrationTest {

    private static final String USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";
    private static final String TOKEN_NAME = "dawnward";
    private static final String ADMIN_PASSWORD = "AdminPass123";

    @Autowired
    MockMvc mockMvc;

    @Autowired
    UserMapper userMapper;

    @Test
    void keepingUserNameAndChangingRole_updatesRoleOnly() throws Exception {
        Cookie adminCookie = login(insertAdmin());
        User target = insertTarget();

        edit(adminCookie, """
            {"id":%d,"userName":"%s","userRole":%d}
            """.formatted(target.getId(), target.getUserName(), UserRoleEnums.ADMIN.getCode()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200));

        User stored = userMapper.selectById(target.getId());
        assertEquals(UserRoleEnums.ADMIN.getCode(), stored.getUserRole());
        assertEquals(target.getUserName(), stored.getUserName());
        assertEquals(target.getUserAvatar(), stored.getUserAvatar());
        assertEquals(target.getUserProfile(), stored.getUserProfile());
    }

    @Test
    void changingSeveralFieldsWithAnUnchangedOne_updatesAllChangedAndKeepsOmittedRole() throws Exception {
        Cookie adminCookie = login(insertAdmin());
        User target = insertTarget();

        edit(adminCookie, """
            {"id":%d,"userName":"Renamed %s","userAvatar":"%s","userProfile":"%s"}
            """.formatted(target.getId(), suffix(), "https://img.test/new-" + suffix() + ".png", target.getUserProfile()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200));

        User stored = userMapper.selectById(target.getId());
        assertEquals("Renamed " + suffix(), stored.getUserName());
        assertEquals("https://img.test/new-" + suffix() + ".png", stored.getUserAvatar());
        assertEquals(target.getUserProfile(), stored.getUserProfile());
        assertEquals(target.getUserRole(), stored.getUserRole());
    }

    @Test
    void changingAvatarOnly_keepsProfile() throws Exception {
        Cookie adminCookie = login(insertAdmin());
        User target = insertTarget();

        edit(adminCookie, """
            {"id":%d,"userAvatar":"https://img.test/changed.png"}
            """.formatted(target.getId()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200));

        User stored = userMapper.selectById(target.getId());
        assertEquals("https://img.test/changed.png", stored.getUserAvatar());
        assertEquals(target.getUserProfile(), stored.getUserProfile());
        assertEquals(target.getUserName(), stored.getUserName());
        assertEquals(target.getUserRole(), stored.getUserRole());
    }

    @Test
    void keepingAvatarAndChangingProfile_updatesProfile() throws Exception {
        Cookie adminCookie = login(insertAdmin());
        User target = insertTarget();

        edit(adminCookie, """
            {"id":%d,"userAvatar":"%s","userProfile":"New profile %s"}
            """.formatted(target.getId(), target.getUserAvatar(), suffix()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200));

        User stored = userMapper.selectById(target.getId());
        assertEquals("New profile " + suffix(), stored.getUserProfile());
        assertEquals(target.getUserAvatar(), stored.getUserAvatar());
        assertEquals(target.getUserName(), stored.getUserName());
        assertEquals(target.getUserRole(), stored.getUserRole());
    }

    @Test
    void submittingOnlyUnchangedFields_returns400AndLeavesRowUntouched() throws Exception {
        Cookie adminCookie = login(insertAdmin());
        User target = insertTarget();

        edit(adminCookie, """
            {"id":%d,"userName":"%s","userAvatar":"%s","userRole":%d,"userProfile":"%s"}
            """.formatted(target.getId(), target.getUserName(), target.getUserAvatar(),
                target.getUserRole(), target.getUserProfile()))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value(400))
            .andExpect(jsonPath("$.message").value("用户信息未发生变化"));

        User stored = userMapper.selectById(target.getId());
        assertEquals(target.getUserName(), stored.getUserName());
        assertEquals(target.getUserAvatar(), stored.getUserAvatar());
        assertEquals(target.getUserRole(), stored.getUserRole());
        assertEquals(target.getUserProfile(), stored.getUserProfile());
    }

    private org.springframework.test.web.servlet.ResultActions edit(Cookie cookie, String body) throws Exception {
        return mockMvc.perform(put("/user/admin")
            .cookie(cookie)
            .header(HttpHeaders.USER_AGENT, USER_AGENT)
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
    }

    private final String suffix = UUID.randomUUID().toString().substring(0, 8);

    private String suffix() {
        return suffix;
    }

    private String insertAdmin() {
        String account = "adm_" + suffix;
        User admin = new User();
        admin.setUserAccount(account);
        admin.setUserPassword(BCrypt.withDefaults().hashToString(CommonConstant.BCRYPT_ROUNDS, ADMIN_PASSWORD.toCharArray()));
        admin.setUserRole(UserRoleEnums.ADMIN.getCode());
        userMapper.insert(admin);
        return account;
    }

    private User insertTarget() {
        User target = new User();
        target.setUserAccount("tgt_" + suffix);
        target.setUserPassword(BCrypt.withDefaults().hashToString(CommonConstant.BCRYPT_ROUNDS, "TargetPass123".toCharArray()));
        target.setUserRole(UserRoleEnums.NORMAL.getCode());
        target.setUserName("Target " + suffix);
        target.setUserAvatar("https://img.test/old-" + suffix + ".png");
        target.setUserProfile("Old profile " + suffix);
        userMapper.insert(target);
        return target;
    }

    /** Logs in over HTTP and returns the Sa-Token session cookie set by the login response. */
    private Cookie login(String account) throws Exception {
        String body = """
            {"userAccount":"%s","userPassword":"%s"}
            """.formatted(account, ADMIN_PASSWORD);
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
