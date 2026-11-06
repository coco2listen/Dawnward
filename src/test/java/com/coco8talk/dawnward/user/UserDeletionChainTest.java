package com.coco8talk.dawnward.user;

import at.favre.lib.crypto.bcrypt.BCrypt;
import com.coco8talk.dawnward.AbstractIntegrationTest;
import com.coco8talk.dawnward.auth.api.AuthSessionApi;
import com.coco8talk.dawnward.auth.api.UserRoleEnums;
import com.coco8talk.dawnward.filestorage.service.impl.AvatarServiceImpl;
import com.coco8talk.dawnward.common.constant.CommonConstant;
import com.coco8talk.dawnward.user.api.UserApi;
import com.coco8talk.dawnward.user.model.entity.User;
import com.coco8talk.dawnward.user.mapper.UserMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 用户删除链路（Issue #17）：先确认数据库删除成功再清理会话与外部头像；
 * 头像清理失败只记录可观察的错误日志，不影响数据库删除结果。
 */
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class UserDeletionChainTest extends AbstractIntegrationTest {

    private static final String USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";
    private static final String SA_TOKEN_NAME = "dawnward";
    private static final String PASSWORD = "Passw0rd123";

    @Autowired
    MockMvc mockMvc;
    @Autowired
    JdbcTemplate jdbcTemplate;

    @MockitoSpyBean
    UserMapper userMapper;
    @MockitoSpyBean
    AvatarServiceImpl avatarService;
    @MockitoSpyBean
    AuthSessionApi authSessionApi;
    @MockitoSpyBean
    UserApi userApi;

    @Test
    void deleteUser_success_marksDeletedAndCleansAvatarWithUserId() throws Exception {
        Cookie adminCookie = login(insertUser("adm", UserRoleEnums.ADMIN));
        User target = insertUser("tgt", UserRoleEnums.NORMAL);
        Cookie targetCookie = login(target);
        doNothing().when(avatarService).onUserDeleted(anyLong());

        deleteUser(adminCookie, target.getId())
            .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));

        assertThat(deletedOf(target.getId())).isNotZero();
        verify(avatarService).onUserDeleted(target.getId());
        mockMvc.perform(get("/user/me").cookie(targetCookie).header(HttpHeaders.USER_AGENT, USER_AGENT))
            .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value(401));
    }

    @Test
    void deleteUser_databaseDeleteReturnsZero_failsWithoutCleanup() throws Exception {
        Cookie adminCookie = login(insertUser("adm", UserRoleEnums.ADMIN));
        User target = insertUser("tgt", UserRoleEnums.NORMAL);
        Cookie targetCookie = login(target);
        doReturn(0).when(userMapper).deleteById(anyLong());

        deleteUser(adminCookie, target.getId())
            .andExpect(status().isInternalServerError()).andExpect(jsonPath("$.code").value(500));

        assertThat(deletedOf(target.getId())).isZero();
        verify(avatarService, never()).onUserDeleted(anyLong());
        mockMvc.perform(get("/user/me").cookie(targetCookie).header(HttpHeaders.USER_AGENT, USER_AGENT))
            .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
    }

    @Test
    void deleteUser_databaseDeleteThrows_failsWithoutCleanup() throws Exception {
        Cookie adminCookie = login(insertUser("adm", UserRoleEnums.ADMIN));
        User target = insertUser("tgt", UserRoleEnums.NORMAL);
        Cookie targetCookie = login(target);
        doThrow(new IllegalStateException("boom")).when(userMapper).deleteById(anyLong());

        deleteUser(adminCookie, target.getId())
            .andExpect(status().isInternalServerError()).andExpect(jsonPath("$.code").value(500));

        assertThat(deletedOf(target.getId())).isZero();
        verify(avatarService, never()).onUserDeleted(anyLong());
        mockMvc.perform(get("/user/me").cookie(targetCookie).header(HttpHeaders.USER_AGENT, USER_AGENT))
            .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
    }

    @Test
    void deleteUser_sessionLogoutThrows_rollsBackWithoutAvatarCleanup() throws Exception {
        Cookie adminCookie = login(insertUser("adm", UserRoleEnums.ADMIN));
        User target = insertUser("tgt", UserRoleEnums.NORMAL);
        Cookie targetCookie = login(target);
        doThrow(new IllegalStateException("redis down")).when(authSessionApi).logoutById(target.getId());

        deleteUser(adminCookie, target.getId())
            .andExpect(status().isInternalServerError()).andExpect(jsonPath("$.code").value(500));

        assertThat(deletedOf(target.getId())).isZero();
        verify(avatarService, never()).onUserDeleted(anyLong());
        mockMvc.perform(get("/user/me").cookie(targetCookie).header(HttpHeaders.USER_AGENT, USER_AGENT))
            .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
    }

    @Test
    void deleteUser_avatarCleanupFails_stillDeletedAndLogsError(CapturedOutput output) throws Exception {
        Cookie adminCookie = login(insertUser("adm", UserRoleEnums.ADMIN));
        User target = insertUser("tgt", UserRoleEnums.NORMAL);
        doThrow(new IllegalStateException("cos down")).when(avatarService).onUserDeleted(anyLong());

        deleteUser(adminCookie, target.getId())
            .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));

        assertThat(deletedOf(target.getId())).isNotZero();
        verify(avatarService).onUserDeleted(target.getId());
        assertThat(output.getAll())
            .contains("用户删除后清理关联数据失败，userId=" + target.getId())
            .contains("java.lang.IllegalStateException: cos down");
    }

    @Test
    void deleteUser_sameAccountRegisteredAndDeletedTwice_secondDeleteSucceeds() throws Exception {
        Cookie adminCookie = login(insertUser("adm", UserRoleEnums.ADMIN));
        String account = "tw" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);

        long firstId = register(account);
        deleteUser(adminCookie, firstId).andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
        long secondId = register(account);
        assertThat(secondId).isNotEqualTo(firstId);
        deleteUser(adminCookie, secondId).andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));

        assertThat(deletedOf(firstId)).isEqualTo(firstId);
        assertThat(deletedOf(secondId)).isEqualTo(secondId);
    }

    @Test
    void confirmAvatarUpload_userSoftDeletedAfterExistenceCheck_avatarNotUpdated() throws Exception {
        User user = insertUser("avt", UserRoleEnums.NORMAL);
        Cookie cookie = login(user);
        doAnswer(invocation -> {
            Object view = invocation.callRealMethod();
            jdbcTemplate.update("update user set deleted = id where id = ?", user.getId());
            return view;
        }).when(userApi).getById(anyLong());

        mockMvc.perform(get("/avatar/confirmAvatarUpload").cookie(cookie).header(HttpHeaders.USER_AGENT, USER_AGENT));

        String avatar = jdbcTemplate.queryForObject(
            "select user_avatar from user where id = ?", String.class, user.getId());
        assertThat(avatar).isNull();
    }

    // ========== helpers ==========

    private long register(String account) throws Exception {
        MvcResult result = mockMvc.perform(post("/user/register")
                .header(HttpHeaders.USER_AGENT, USER_AGENT)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"userAccount":"%s","userPassword":"Passw0rd!","checkPassword":"Passw0rd!"}
                    """.formatted(account)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200))
            .andReturn();
        return Long.parseLong(com.jayway.jsonpath.JsonPath
            .read(result.getResponse().getContentAsString(), "$.data").toString());
    }

    private ResultActions deleteUser(Cookie admin, Long userId) throws Exception {
        return mockMvc.perform(delete("/user/admin").cookie(admin).header(HttpHeaders.USER_AGENT, USER_AGENT)
            .contentType(MediaType.APPLICATION_JSON).content("{\"id\":%d}".formatted(userId)));
    }

    private long deletedOf(Long userId) {
        return jdbcTemplate.queryForObject("select deleted from user where id = ?", Long.class, userId);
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
