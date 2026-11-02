package com.coco8talk.dawnward.platform;

import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 认证 Cookie {@code dawnward} 由 Sa-Token 自身的 Cookie 配置写出并带 HttpOnly。 */
class AuthCookieHttpOnlyTest extends PasswordLogScenarios {

    @Test
    void loginSetsHttpOnlyAuthCookie_andCookieAccessesProtectedEndpoint() throws Exception {
        Secrets s = new Secrets();
        register(s.account, s.password, s.checkPassword);

        MvcResult login = loginResult(s.account, s.password);

        Cookie cookie = login.getResponse().getCookie(SA_TOKEN_NAME);
        assertThat(cookie).isNotNull();
        assertThat(cookie.isHttpOnly()).isTrue();
        assertThat(login.getResponse().getHeaders(HttpHeaders.SET_COOKIE))
            .anySatisfy(header -> assertThat(header).startsWith(SA_TOKEN_NAME + "=").containsIgnoringCase("HttpOnly"));

        mockMvc.perform(get("/user/me").cookie(cookie))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200))
            .andExpect(jsonPath("$.data.userAccount").value(s.account));
    }

    @Test
    void protectedEndpointWithoutCookie_returns401WithCode401() throws Exception {
        mockMvc.perform(get("/user/me"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value(401));
    }
}
