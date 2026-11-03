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
import org.springframework.test.web.servlet.ResultActions;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * When an admin changes another user's role, the target's sessions are revoked so the old role is
 * never used for authorization; the target must log in again. Editing oneself keeps the session.
 */
@AutoConfigureMockMvc
class AdminRoleChangeRevokesSessionTest extends AbstractIntegrationTest {

    private static final String USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";
    private static final String TOKEN_NAME = "dawnward";
    private static final String PASSWORD = "Passw0rd123";

    @Autowired
    MockMvc mockMvc;

    @Autowired
    UserMapper userMapper;

    private final String suffix = UUID.randomUUID().toString().substring(0, 8);

    @Test
    void demotedAdmin_oldSessionGetsUnauthorized() throws Exception {
        User admin = insertUser("adm", UserRoleEnums.ADMIN);
        User target = insertUser("tgt", UserRoleEnums.ADMIN);
        Cookie adminCookie = login(admin);
        Cookie targetCookie = login(target);
        probeAdminApi(targetCookie, target.getId()).andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));

        edit(adminCookie, "{\"id\":%d,\"userRole\":%d}".formatted(target.getId(), UserRoleEnums.NORMAL.getCode()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200));

        probeAdminApi(targetCookie, target.getId()).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value(401));
        assertEquals(UserRoleEnums.NORMAL.getCode(), userMapper.selectById(target.getId()).getUserRole());
    }

    @Test
    void promotedUser_oldSessionRevoked_newLoginGetsAdminAccess() throws Exception {
        User admin = insertUser("adm", UserRoleEnums.ADMIN);
        User target = insertUser("tgt", UserRoleEnums.NORMAL);
        Cookie adminCookie = login(admin);
        Cookie oldCookie = login(target);

        edit(adminCookie, "{\"id\":%d,\"userRole\":%d}".formatted(target.getId(), UserRoleEnums.ADMIN.getCode()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200));

        probeAdminApi(oldCookie, target.getId()).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value(401));
        Cookie newCookie = login(target);
        probeAdminApi(newCookie, target.getId()).andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
        assertEquals(UserRoleEnums.ADMIN.getCode(), userMapper.selectById(target.getId()).getUserRole());
    }

    @Test
    void adminEditingSelf_staysLoggedInAndSessionUpdated() throws Exception {
        User admin = insertUser("adm", UserRoleEnums.ADMIN);
        Cookie adminCookie = login(admin);

        edit(adminCookie, "{\"id\":%d,\"userAvatar\":\"https://img.test/self-%s.png\"}".formatted(admin.getId(), suffix))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200));

        mockMvc.perform(get("/user/me").cookie(adminCookie).header(HttpHeaders.USER_AGENT, USER_AGENT))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200))
            .andExpect(jsonPath("$.data.userAvatar").value("https://img.test/self-" + suffix + ".png"));
        assertEquals("https://img.test/self-" + suffix + ".png", userMapper.selectById(admin.getId()).getUserAvatar());
    }

    @Test
    void adminChangingOwnRole_staysLoggedIn() throws Exception {
        User admin = insertUser("adm", UserRoleEnums.ADMIN);
        Cookie adminCookie = login(admin);

        edit(adminCookie, "{\"id\":%d,\"userRole\":%d}".formatted(admin.getId(), UserRoleEnums.NORMAL.getCode()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200));

        mockMvc.perform(get("/user/me").cookie(adminCookie).header(HttpHeaders.USER_AGENT, USER_AGENT))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200))
            .andExpect(jsonPath("$.data.userRole").value(UserRoleEnums.NORMAL.getCode()));
        assertEquals(UserRoleEnums.NORMAL.getCode(), userMapper.selectById(admin.getId()).getUserRole());
    }

    @Test
    void editingOtherUsersNonRoleField_keepsTargetSession() throws Exception {
        User admin = insertUser("adm", UserRoleEnums.ADMIN);
        User target = insertUser("tgt", UserRoleEnums.NORMAL);
        Cookie adminCookie = login(admin);
        Cookie targetCookie = login(target);

        edit(adminCookie, "{\"id\":%d,\"userName\":\"Renamed %s\"}".formatted(target.getId(), suffix))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200));

        mockMvc.perform(get("/user/me").cookie(targetCookie).header(HttpHeaders.USER_AGENT, USER_AGENT))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200));
        assertEquals("Renamed " + suffix, userMapper.selectById(target.getId()).getUserName());
    }

    @Test
    void editingOtherUserWithUnchangedRole_keepsTargetSession() throws Exception {
        User admin = insertUser("adm", UserRoleEnums.ADMIN);
        User target = insertUser("tgt", UserRoleEnums.NORMAL);
        Cookie adminCookie = login(admin);
        Cookie targetCookie = login(target);

        edit(adminCookie, "{\"id\":%d,\"userName\":\"Renamed %s\",\"userRole\":%d}"
            .formatted(target.getId(), suffix, UserRoleEnums.NORMAL.getCode()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200));

        mockMvc.perform(get("/user/me").cookie(targetCookie).header(HttpHeaders.USER_AGENT, USER_AGENT))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200));
        assertEquals(UserRoleEnums.NORMAL.getCode(), userMapper.selectById(target.getId()).getUserRole());
    }

    private ResultActions probeAdminApi(Cookie cookie, Long userId) throws Exception {
        return mockMvc.perform(get("/user/admin/" + userId).cookie(cookie).header(HttpHeaders.USER_AGENT, USER_AGENT));
    }

    private ResultActions edit(Cookie cookie, String body) throws Exception {
        return mockMvc.perform(put("/user/admin")
            .cookie(cookie)
            .header(HttpHeaders.USER_AGENT, USER_AGENT)
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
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
        String body = """
            {"userAccount":"%s","userPassword":"%s"}
            """.formatted(user.getUserAccount(), PASSWORD);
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
