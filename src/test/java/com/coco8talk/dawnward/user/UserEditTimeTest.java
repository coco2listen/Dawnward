package com.coco8talk.dawnward.user;

import at.favre.lib.crypto.bcrypt.BCrypt;
import com.coco8talk.dawnward.AbstractIntegrationTest;
import com.coco8talk.dawnward.auth.api.UserRoleEnums;
import com.coco8talk.dawnward.common.constant.CommonConstant;
import com.coco8talk.dawnward.user.api.UserApi;
import com.coco8talk.dawnward.user.mapper.UserMapper;
import com.coco8talk.dawnward.user.model.entity.User;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import java.time.LocalDateTime;
import java.time.Period;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 用户的编辑时间只记录人主动编辑资料：本人改资料任一字段、更新头像、管理员编辑时资料字段确有变化才刷新；
 * 只改角色、修改密码、续期会员、软删除都不刷新。每个用例先把 edit_time 置为一天前，再经入口操作后读回。
 */
@AutoConfigureMockMvc
class UserEditTimeTest extends AbstractIntegrationTest {

    private static final String USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";
    private static final String PASSWORD = "Passw0rd123";
    private static final LocalDateTime LONG_AGO = LocalDateTime.now().minusDays(1).withNano(0);

    @Autowired
    MockMvc mockMvc;
    @Autowired
    UserMapper userMapper;
    @Autowired
    UserApi userApi;
    @Autowired
    JdbcTemplate jdbc;

    private final String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 8);

    @ParameterizedTest
    @ValueSource(strings = {
        "\"userName\":\"n-%s\"",
        "\"userAvatar\":\"https://img.test/%s.png\"",
        "\"userProfile\":\"profile %s\"",
        "\"phoneNumber\":\"13800000000\"",
        "\"email\":\"%s@test.com\"",
        "\"grade\":3",
        "\"workExperience\":\"work %s\"",
        "\"expertiseDirection\":\"direction %s\""
    })
    void selfEditAnyField_refreshesEditTime(String fieldTemplate) throws Exception {
        User user = insertUser(UserRoleEnums.NORMAL);
        Cookie cookie = login(user);
        resetEditTime(user);

        mockMvc.perform(put("/user/me").cookie(cookie).header(HttpHeaders.USER_AGENT, USER_AGENT)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{" + fieldTemplate.replace("%s", suffix) + "}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));

        assertRefreshed(user);
    }

    @Test
    void avatarUpdate_refreshesEditTime() throws Exception {
        User user = insertUser(UserRoleEnums.NORMAL);
        Cookie cookie = login(user);
        resetEditTime(user);

        mockMvc.perform(get("/avatar/confirmAvatarUpload").cookie(cookie).header(HttpHeaders.USER_AGENT, USER_AGENT))
            .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));

        assertRefreshed(user);
    }

    @Test
    void adminEditChangingProfileField_refreshesEditTime() throws Exception {
        Cookie admin = login(insertUser(UserRoleEnums.ADMIN));
        User target = insertUser(UserRoleEnums.NORMAL);
        resetEditTime(target);

        adminEdit(admin, "{\"id\":%d,\"userProfile\":\"changed %s\"}".formatted(target.getId(), suffix))
            .andExpect(status().isOk());

        assertRefreshed(target);
    }

    @Test
    void adminEditChangingRoleAndProfile_refreshesEditTime() throws Exception {
        Cookie admin = login(insertUser(UserRoleEnums.ADMIN));
        User target = insertUser(UserRoleEnums.NORMAL);
        resetEditTime(target);

        adminEdit(admin, "{\"id\":%d,\"userRole\":%d,\"userProfile\":\"changed %s\"}"
            .formatted(target.getId(), UserRoleEnums.ADMIN.getCode(), suffix)).andExpect(status().isOk());

        assertRefreshed(target);
    }

    @Test
    void adminEditChangingRoleOnly_keepsEditTime() throws Exception {
        Cookie admin = login(insertUser(UserRoleEnums.ADMIN));
        User target = insertUser(UserRoleEnums.NORMAL);
        resetEditTime(target);

        adminEdit(admin, "{\"id\":%d,\"userRole\":%d}".formatted(target.getId(), UserRoleEnums.ADMIN.getCode()))
            .andExpect(status().isOk());

        assertThat(userMapper.selectById(target.getId()).getUserRole()).isEqualTo(UserRoleEnums.ADMIN.getCode());
        assertKept(target);
    }

    @Test
    void adminEditResendingUnchangedNameWithRoleChange_keepsEditTime() throws Exception {
        Cookie admin = login(insertUser(UserRoleEnums.ADMIN));
        User target = insertUser(UserRoleEnums.NORMAL);
        resetEditTime(target);

        adminEdit(admin, "{\"id\":%d,\"userName\":\"%s\",\"userRole\":%d}"
            .formatted(target.getId(), target.getUserName(), UserRoleEnums.ADMIN.getCode()))
            .andExpect(status().isOk());

        assertKept(target);
    }

    @Test
    void changingPassword_keepsEditTime() throws Exception {
        User user = insertUser(UserRoleEnums.NORMAL);
        Cookie cookie = login(user);
        resetEditTime(user);

        mockMvc.perform(put("/user/me/password").cookie(cookie).header(HttpHeaders.USER_AGENT, USER_AGENT)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"password\":\"NewPass456\",\"checkPassword\":\"NewPass456\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));

        assertKept(user);
    }

    /** 续期没有 HTTP 入口（只由支付回调触发），这里经 user 模块的公开 API 验证。 */
    @Test
    void extendingMembership_keepsEditTime() {
        User user = insertUser(UserRoleEnums.NORMAL);
        resetEditTime(user);

        userApi.extendMembership(user.getId(), Period.ofMonths(1));

        assertThat(userMapper.selectById(user.getId()).getVipExpireTime()).isNotNull();
        assertKept(user);
    }

    @Test
    void softDelete_keepsEditTime() throws Exception {
        Cookie admin = login(insertUser(UserRoleEnums.ADMIN));
        User target = insertUser(UserRoleEnums.NORMAL);
        resetEditTime(target);

        mockMvc.perform(delete("/user/admin").cookie(admin).header(HttpHeaders.USER_AGENT, USER_AGENT)
                .contentType(MediaType.APPLICATION_JSON).content("{\"id\":%d}".formatted(target.getId())))
            .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));

        assertThat(userMapper.selectById(target.getId())).isNull();
        assertKept(target);
    }

    // ========== helpers ==========

    private ResultActions adminEdit(Cookie cookie, String body) throws Exception {
        return mockMvc.perform(put("/user/admin").cookie(cookie).header(HttpHeaders.USER_AGENT, USER_AGENT)
            .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private void resetEditTime(User user) {
        jdbc.update("update user set edit_time = ? where id = ?", LONG_AGO, user.getId());
    }

    /** 绕过逻辑删除过滤直接读取，使软删除后的行也能断言。 */
    private LocalDateTime editTime(User user) {
        return jdbc.queryForObject("select edit_time from user where id = ?", LocalDateTime.class, user.getId());
    }

    private void assertRefreshed(User user) {
        assertThat(editTime(user)).isAfter(LONG_AGO);
    }

    private void assertKept(User user) {
        assertThat(editTime(user)).isEqualTo(LONG_AGO);
    }

    private User insertUser(UserRoleEnums role) {
        User user = new User();
        user.setUserAccount("u_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12));
        user.setUserPassword(BCrypt.withDefaults().hashToString(CommonConstant.BCRYPT_ROUNDS, PASSWORD.toCharArray()));
        user.setUserRole(role.getCode());
        user.setUserName("name " + UUID.randomUUID().toString().substring(0, 8));
        user.setUserProfile("old profile");
        userMapper.insert(user);
        return user;
    }

    private Cookie login(User user) throws Exception {
        MvcResult result = mockMvc.perform(post("/user/login")
                .header(HttpHeaders.USER_AGENT, USER_AGENT)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"userAccount\":\"%s\",\"userPassword\":\"%s\"}".formatted(user.getUserAccount(), PASSWORD)))
            .andExpect(jsonPath("$.code").value(200))
            .andReturn();
        Cookie cookie = result.getResponse().getCookie("dawnward");
        assertNotNull(cookie, "login must set the Sa-Token session cookie");
        return cookie;
    }
}
