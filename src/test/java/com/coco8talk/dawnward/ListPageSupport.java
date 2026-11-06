package com.coco8talk.dawnward;

import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * 列表分页集成测试共用的 HTTP 辅助:注册登录拿 Sa-Token cookie、读取分页响应。
 */
public final class ListPageSupport {

    private static final String USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";

    /** Sa-Token token-name(同时是 cookie 名),见 application.yml。 */
    private static final String SA_TOKEN_NAME = "dawnward";

    private ListPageSupport() {
    }

    /** 一页分页响应:HTTP 状态码、{@code ApiResponse.code}、总数与本页题目标题。 */
    public record PageResult(int status, int code, long total, List<String> titles) {
    }

    /** 注册唯一账号并登录,返回账号名与 cookie。 */
    public record Login(String account, Cookie cookie) {
    }

    public static Login registerAndLogin(MockMvc mockMvc) throws Exception {
        String account = "u" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        String register = """
            {"userAccount":"%s","userPassword":"Passw0rd!","checkPassword":"Passw0rd!"}
            """.formatted(account);
        MvcResult registered = mockMvc.perform(post("/user/register")
                .header(HttpHeaders.USER_AGENT, USER_AGENT)
                .contentType(MediaType.APPLICATION_JSON).content(register))
            .andReturn();
        assertThat(registered.getResponse().getStatus()).as(registered.getResponse().getContentAsString()).isEqualTo(200);

        String login = """
            {"userAccount":"%s","userPassword":"Passw0rd!"}
            """.formatted(account);
        MvcResult loggedIn = mockMvc.perform(post("/user/login")
                .header(HttpHeaders.USER_AGENT, USER_AGENT)
                .contentType(MediaType.APPLICATION_JSON).content(login))
            .andReturn();
        assertThat(loggedIn.getResponse().getStatus()).as(loggedIn.getResponse().getContentAsString()).isEqualTo(200);
        Cookie cookie = loggedIn.getResponse().getCookie(SA_TOKEN_NAME);
        assertThat(cookie).as("登录应下发 Sa-Token cookie").isNotNull();
        return new Login(account, cookie);
    }

    /** GET 一页列表并返回原始响应体。 */
    public static String getBody(MockMvc mockMvc, Cookie cookie, String path, int current, int pageSize)
        throws Exception {
        return mockMvc.perform(get(path)
                .param("current", String.valueOf(current))
                .param("pageSize", String.valueOf(pageSize))
                .cookie(cookie)
                .header(HttpHeaders.USER_AGENT, USER_AGENT))
            .andReturn().getResponse().getContentAsString();
    }

    /** GET 一页列表;失败响应时 {@code total}/{@code titles} 为 0/空。 */
    public static PageResult getPage(MockMvc mockMvc, Cookie cookie, String path, int current, int pageSize)
        throws Exception {
        MvcResult result = mockMvc.perform(get(path)
                .param("current", String.valueOf(current))
                .param("pageSize", String.valueOf(pageSize))
                .cookie(cookie)
                .header(HttpHeaders.USER_AGENT, USER_AGENT))
            .andReturn();
        String body = result.getResponse().getContentAsString();
        int code = JsonPath.read(body, "$.code");
        if (result.getResponse().getStatus() != 200) {
            return new PageResult(result.getResponse().getStatus(), code, 0, List.of());
        }
        Number total = JsonPath.read(body, "$.data.total");
        List<String> titles = JsonPath.read(body, "$.data.records[*].title");
        return new PageResult(result.getResponse().getStatus(), code, total.longValue(), titles);
    }
}
