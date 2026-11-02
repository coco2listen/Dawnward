package com.coco8talk.dawnward.platform;

import com.coco8talk.dawnward.AbstractIntegrationTest;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springdoc.webmvc.api.OpenApiWebMvcResource;
import org.springdoc.webmvc.ui.SwaggerWelcomeWebMvc;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@code prod} 配置下文档端点不可访问。
 *
 * <p>{@link ActiveProfiles} 默认继承父类的 {@code test}，因此这里激活的是 {@code test + prod}：
 * {@code application-prod.yml}（仅 prod profile 生效）关闭 springdoc，同时仍复用测试容器与假凭据配置。
 * 该上下文与 {@code test} 上下文的缓存键不同，不影响其它测试。
 *
 * <p>当前全局异常处理器（{@code GlobalExceptionHandler}）会把未命中的静态资源异常统一包装为
 * HTTP 200 + {@code Result.code=500}，而不是 404（“HTTP 状态码与 Result.code 一致”由其它 ticket 处理）。
 * 因此 HTTP 断言以现状为准：响应体是错误的 {@code Result} 而不是 OpenAPI 文档/Swagger UI；
 * 同时直接断言 springdoc 的文档端点 Bean 未注册，证明端点是被配置关闭而不是碰巧失败。
 */
@ActiveProfiles("prod")
class OpenApiDocsDisabledInProdTest extends AbstractIntegrationTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Autowired
    TestRestTemplate restTemplate;

    @Autowired
    ApplicationContext applicationContext;

    @Test
    void springdocEndpointBeans_notRegisteredInProd() {
        assertThat(applicationContext.getBeanNamesForType(OpenApiWebMvcResource.class)).isEmpty();
        assertThat(applicationContext.getBeanNamesForType(SwaggerWelcomeWebMvc.class)).isEmpty();
    }

    @Test
    void apiDocs_notAccessibleInProd() throws IOException {
        assertNotServed("/v3/api-docs");
        assertNotServed("/v3/api-docs.yaml");
        assertNotServed("/v3/api-docs/swagger-config");
    }

    @Test
    void swaggerUi_notAccessibleInProd() throws IOException {
        assertNotServed("/swagger-ui/index.html");
        assertNotServed("/swagger-ui.html");
    }

    private void assertNotServed(String path) throws IOException {
        ResponseEntity<String> response = restTemplate.getForEntity(path, String.class);
        assertThat(response.getStatusCode()).as("%s 的 HTTP 状态码（当前约定）", path).isEqualTo(HttpStatus.OK);
        JsonNode body = MAPPER.readTree(response.getBody());
        assertThat(body.has("openapi")).as("%s 不应返回 OpenAPI 文档", path).isFalse();
        assertThat(body.has("paths")).as("%s 不应返回接口路径", path).isFalse();
        assertThat(body.path("code").asInt()).as("%s 的 Result.code 应为错误码", path).isEqualTo(500);
    }
}
