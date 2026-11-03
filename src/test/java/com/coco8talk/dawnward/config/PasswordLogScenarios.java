package com.coco8talk.dawnward.config;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.coco8talk.dawnward.AbstractIntegrationTest;
import com.coco8talk.dawnward.user.internal.persistence.User;
import com.coco8talk.dawnward.user.internal.persistence.UserMapper;
import jakarta.servlet.http.Cookie;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 注册、登录、修改密码的 HTTP 场景与 DB 断言，供日志相关测试复用。
 * 密码使用唯一标记串，避免日志断言误判。路径不带 {@code /api} 上下文；不清理共享数据库。
 */
@AutoConfigureMockMvc
abstract class PasswordLogScenarios extends AbstractIntegrationTest {

    static final String USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";

    static final String SA_TOKEN_NAME = "dawnward";

    @Autowired
    MockMvc mockMvc;

    @Autowired
    UserMapper userMapper;

    /** 注册 → 登录 → 修改密码 → 用新密码再次登录，并断言每一步的 HTTP 状态码、ApiResponse.code 与 DB 状态。 */
    void runRegisterLoginChangePassword(Secrets s) throws Exception {
        register(s.account, s.password, s.checkPassword);
        String registeredHash = passwordHashOf(s.account);
        assertThat(registeredHash).startsWith("$2").isNotEqualTo(s.password);
        s.hashes.add(registeredHash);

        Cookie cookie = login(s.account, s.password);

        mockMvc.perform(put("/user/me/password")
                .cookie(cookie)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"password":"%s","checkPassword":"%s"}
                    """.formatted(s.newPassword, s.newCheckPassword)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200));
        String changedHash = passwordHashOf(s.account);
        assertThat(changedHash).startsWith("$2").isNotEqualTo(registeredHash).isNotEqualTo(s.newPassword);
        s.hashes.add(changedHash);

        login(s.account, s.newPassword);
    }

    /** 两次密码不一致：HTTP 400 + ApiResponse.code 400，DB 哈希不变。 */
    void runMismatchedPasswordRejected(Secrets s) throws Exception {
        register(s.account, s.password, s.checkPassword);
        String hash = passwordHashOf(s.account);
        s.hashes.add(hash);
        Cookie cookie = login(s.account, s.password);

        mockMvc.perform(put("/user/me/password")
                .cookie(cookie)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"password":"%s","checkPassword":"%s"}
                    """.formatted(s.newPassword, s.newCheckPassword + "x")))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value(400));

        assertThat(passwordHashOf(s.account)).isEqualTo(hash);
    }

    /** 注册时密码、确认密码长度不足：HTTP 400 + ApiResponse.code 400，且未创建用户。 */
    void runShortRegisterRejected(Secrets s) throws Exception {
        mockMvc.perform(post("/user/register")
                .header(HttpHeaders.USER_AGENT, USER_AGENT)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"userAccount":"%s","userPassword":"%s","checkPassword":"%s"}
                    """.formatted(s.account, s.shortPassword, s.shortCheckPassword)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value(400));

        assertThat(userMapper.selectCount(new LambdaQueryWrapper<User>().eq(User::getUserAccount, s.account)))
            .isZero();
    }

    /** 修改密码时新密码、确认密码长度不足：HTTP 400 + ApiResponse.code 400，DB 哈希不变且旧密码仍可登录。 */
    void runShortPasswordChangeRejected(Secrets s) throws Exception {
        register(s.account, s.password, s.checkPassword);
        String hash = passwordHashOf(s.account);
        s.hashes.add(hash);
        Cookie cookie = login(s.account, s.password);

        mockMvc.perform(put("/user/me/password")
                .cookie(cookie)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"password":"%s","checkPassword":"%s"}
                    """.formatted(s.shortPassword, s.shortCheckPassword)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value(400));

        assertThat(passwordHashOf(s.account)).isEqualTo(hash);
        login(s.account, s.password);
    }

    void register(String account, String password, String checkPassword) throws Exception {
        mockMvc.perform(post("/user/register")
                .header(HttpHeaders.USER_AGENT, USER_AGENT)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"userAccount":"%s","userPassword":"%s","checkPassword":"%s"}
                    """.formatted(account, password, checkPassword)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200));
    }

    Cookie login(String account, String password) throws Exception {
        MvcResult result = loginResult(account, password);
        Cookie cookie = result.getResponse().getCookie(SA_TOKEN_NAME);
        assertThat(cookie).as("login must set the Sa-Token session cookie").isNotNull();
        return cookie;
    }

    MvcResult loginResult(String account, String password) throws Exception {
        return mockMvc.perform(post("/user/login")
                .header(HttpHeaders.USER_AGENT, USER_AGENT)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"userAccount":"%s","userPassword":"%s"}
                    """.formatted(account, password)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200))
            .andReturn();
    }

    String passwordHashOf(String account) {
        User user = userMapper.selectOne(new LambdaQueryWrapper<User>().eq(User::getUserAccount, account));
        assertThat(user).as("user %s must exist in DB", account).isNotNull();
        return user.getUserPassword();
    }

    /** 一次场景使用的唯一账号与密码标记串，以及过程中观察到的 BCrypt 哈希。 */
    static final class Secrets {
        final String tag = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        final String account = "pl_" + tag;
        final String password = "Old" + tag + "!";
        final String checkPassword = password;
        final String newPassword = "New" + tag + "!";
        final String newCheckPassword = newPassword;
        /** 长度均为 7（小于最小长度 8），用于触发校验失败。 */
        final String shortPassword = "Zp" + tag.substring(0, 5);
        final String shortCheckPassword = "Zc" + tag.substring(5);
        final java.util.List<String> hashes = new java.util.ArrayList<>();
    }
}
