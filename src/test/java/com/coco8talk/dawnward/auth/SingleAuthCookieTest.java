package com.coco8talk.dawnward.auth;

import com.coco8talk.dawnward.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 登录只下发 Sa-Token 的一个 {@code dawnward} Cookie，且 Redis 中没有 HttpSession 会话。
 * 防止重新引入 Spring Session 后与 Sa-Token 的同名 Cookie 互相覆盖（#71、#72）。
 */
@AutoConfigureMockMvc
class SingleAuthCookieTest extends AbstractIntegrationTest {

    private static final String USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";

    @Autowired
    MockMvc mockMvc;

    @Autowired
    StringRedisTemplate redis;

    @Test
    void login_setsOnlySaTokenCookie_andCreatesNoHttpSession() throws Exception {
        String account = "cookie_user";
        mockMvc.perform(post("/user/register")
                .header(HttpHeaders.USER_AGENT, USER_AGENT)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"userAccount":"%s","userPassword":"Passw0rd!","checkPassword":"Passw0rd!"}
                    """.formatted(account)))
            .andExpect(status().isOk());

        MvcResult login = mockMvc.perform(post("/user/login")
                .header(HttpHeaders.USER_AGENT, USER_AGENT)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"userAccount":"%s","userPassword":"Passw0rd!"}
                    """.formatted(account)))
            .andExpect(status().isOk())
            .andReturn();

        List<String> setCookies = login.getResponse().getHeaders(HttpHeaders.SET_COOKIE);
        assertThat(setCookies).hasSize(1);
        assertThat(setCookies.get(0)).startsWith("dawnward=");
        assertThat(login.getRequest().getSession(false)).isNull();
        assertThat(redis.keys("spring:session:*")).isEmpty();
    }
}
