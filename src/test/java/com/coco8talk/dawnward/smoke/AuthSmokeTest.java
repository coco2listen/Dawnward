package com.coco8talk.dawnward.smoke;

import com.coco8talk.dawnward.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Critical-path smoke test: a new account can register and then log in.
 *
 * <p>The controller returns HTTP 200 even on business errors (it wraps failures in the
 * {@code Result} envelope), so asserting on {@code $.code == 200} is the meaningful check,
 * not the HTTP status alone.
 *
 * <p>Paths omit the {@code /api} context-path on purpose: MockMvc dispatches below the
 * servlet context-path, matching the controller's {@code @RequestMapping("/user")} directly.
 */
@AutoConfigureMockMvc
class AuthSmokeTest extends AbstractIntegrationTest {

    @Autowired
    MockMvc mockMvc;

    /** Login derives the device from User-Agent and rejects requests without one, so send a real UA. */
    private static final String USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";

    @Test
    void register_then_login_succeeds() throws Exception {
        String register = """
            {"userAccount":"smoke_user","userPassword":"Passw0rd!","checkPassword":"Passw0rd!"}
            """;
        mockMvc.perform(post("/user/register")
                .header(HttpHeaders.USER_AGENT, USER_AGENT)
                .contentType(MediaType.APPLICATION_JSON).content(register))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200))
            .andExpect(jsonPath("$.data").exists());

        String login = """
            {"userAccount":"smoke_user","userPassword":"Passw0rd!"}
            """;
        mockMvc.perform(post("/user/login")
                .header(HttpHeaders.USER_AGENT, USER_AGENT)
                .contentType(MediaType.APPLICATION_JSON).content(login))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200))
            .andExpect(jsonPath("$.data").exists());
    }
}
