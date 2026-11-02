package com.coco8talk.dawnward.platform.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.servers.Server;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * OpenAPI 文档元信息配置：标题、版本、描述与服务器地址。
 *
 * <p>服务器地址使用应用上下文路径，保证导出的契约中路径与实际访问路径（含 {@code /api}）一致。
 *
 * @author coco8talk
 */
@Configuration
public class OpenApiConfig {

    /**
     * 文档标题
     */
    private static final String TITLE = "Dawnward API";

    /**
     * 文档描述
     */
    private static final String DESCRIPTION = "Dawnward 题库平台后端接口文档。所有接口统一返回 Result 封装，HTTP 状态码与 Result.code 一致（成功为 200，失败为对应的 4xx/5xx）。";

    /**
     * 构建 OpenAPI 文档元信息
     *
     * @param version     接口文档版本，与项目版本保持一致（由 Maven 资源过滤写入 {@code application.yml} 的 {@code coco8talk.openapi.version}）
     * @param contextPath 应用上下文路径
     * @return OpenAPI 文档元信息
     */
    @Bean
    public OpenAPI dawnwardOpenApi(@Value("${coco8talk.openapi.version}") String version,
                                   @Value("${server.servlet.context-path:/}") String contextPath) {
        return new OpenAPI()
            .info(new Info()
                .title(TITLE)
                .version(version)
                .description(DESCRIPTION))
            .addServersItem(new Server().url(contextPath).description("应用上下文路径"));
    }

    /**
     * 错误响应的状态码与说明。HTTP 状态码与 {@code Result.code} 一致，响应体均为 {@code Result} 封装。
     */
    private static final Map<String, String> ERROR_RESPONSES = errorResponses();

    private static Map<String, String> errorResponses() {
        Map<String, String> responses = new LinkedHashMap<>();
        responses.put("400", "请求参数错误、校验失败或请求体无法解析；HTTP 状态码与 Result.code 一致，均为 400");
        responses.put("401", "未登录或登录态无效；HTTP 状态码与 Result.code 一致，均为 401");
        responses.put("403", "权限不足；HTTP 状态码与 Result.code 一致，均为 403");
        responses.put("404", "资源不存在；HTTP 状态码与 Result.code 一致，均为 404");
        responses.put("409", "请求与当前状态冲突，如重复点赞、重复收藏；HTTP 状态码与 Result.code 一致，均为 409");
        responses.put("500", "服务器内部错误；HTTP 状态码与 Result.code 一致，均为 500");
        return responses;
    }

    /**
     * 为每个接口补充统一的错误响应：HTTP 状态码与 {@code Result.code} 一致，响应体引用 {@code ResultVoid}。
     *
     * <p>错误响应登记在 {@code components.responses} 中复用；接口自身已声明的同码响应不会被覆盖。
     *
     * @return OpenAPI 文档定制器
     */
    @Bean
    public OpenApiCustomizer errorResponseCustomizer() {
        return openApi -> {
            if (openApi.getComponents() == null) {
                openApi.setComponents(new Components());
            }
            ERROR_RESPONSES.forEach((status, description) -> openApi.getComponents().addResponses(
                componentName(status),
                new ApiResponse().description(description).content(new Content().addMediaType(
                    "application/json", new MediaType().schema(new Schema<>().$ref("#/components/schemas/ResultVoid"))))));
            if (openApi.getPaths() == null) {
                return;
            }
            openApi.getPaths().values().forEach(pathItem -> pathItem.readOperations().forEach(operation ->
                ERROR_RESPONSES.keySet().forEach(status -> {
                    if (!operation.getResponses().containsKey(status)) {
                        operation.getResponses().addApiResponse(status,
                            new ApiResponse().$ref("#/components/responses/" + componentName(status)));
                    }
                })));
        };
    }

    private static String componentName(String status) {
        return "Error" + status;
    }

    /**
     * 为第三方 MyBatis-Plus 分页对象（{@code Page<T>}）及其排序项补充字段说明。
     *
     * <p>这些类型无法直接添加注解，按字段名补充说明；已有说明的字段不会被覆盖。
     *
     * @return OpenAPI 文档定制器
     */
    @Bean
    public OpenApiCustomizer pageSchemaCustomizer() {
        return openApi -> {
            if (openApi.getComponents() == null || openApi.getComponents().getSchemas() == null) {
                return;
            }
            openApi.getComponents().getSchemas().forEach((name, schema) -> {
                if (name.equals("OrderItem")) {
                    describe(schema, "分页排序项", ORDER_ITEM_FIELDS);
                } else if (name.startsWith("Page") && schema.getProperties() != null
                    && schema.getProperties().containsKey("records")) {
                    describe(schema, "分页查询结果", PAGE_FIELDS);
                }
            });
        };
    }

    private static void describe(Schema<?> schema, String description, Map<String, String> fields) {
        if (schema.getDescription() == null) {
            schema.setDescription(description);
        }
        if (schema.getProperties() == null) {
            return;
        }
        schema.getProperties().forEach((field, property) -> {
            if (property.getDescription() == null && fields.containsKey(field)) {
                property.setDescription(fields.get(field));
            }
        });
    }

    private static final Map<String, String> ORDER_ITEM_FIELDS = Map.of(
        "column", "排序字段",
        "asc", "是否升序，true-升序 false-降序");

    private static final Map<String, String> PAGE_FIELDS = Map.ofEntries(
        Map.entry("records", "当前页数据列表"),
        Map.entry("total", "符合条件的总记录数"),
        Map.entry("size", "每页数量"),
        Map.entry("current", "当前页码"),
        Map.entry("orders", "排序项列表"),
        Map.entry("optimizeCountSql", "是否自动优化 count SQL"),
        Map.entry("searchCount", "是否查询总记录数"),
        Map.entry("optimizeJoinOfCountSql", "是否优化 count SQL 中的 join"),
        Map.entry("maxLimit", "单页分页条数上限"),
        Map.entry("countId", "手动指定 count 查询使用的 MappedStatement id"),
        Map.entry("pages", "总页数"));
}
