package com.coco8talk.dawnward.config;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.info.Info;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.servers.Server;
import io.swagger.v3.core.util.AnnotationsUtils;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.lang.reflect.Field;

/**
 * OpenAPI 元信息注解与公共文档声明的注册配置。
 *
 * <p>服务器地址使用应用上下文路径，保证导出的契约中路径与实际访问路径（含 {@code /api}）一致。
 *
 * @author coco8talk
 */
@Configuration
@OpenAPIDefinition(
    info = @Info(title = "Dawnward API", version = "${coco8talk.openapi.version}",
        description = "Dawnward 题库平台后端接口文档。所有接口统一返回 ApiResponse 封装，HTTP 状态码与 ApiResponse.code 一致（成功为 200，失败为对应的 4xx/5xx）。"),
    servers = @Server(url = "${server.servlet.context-path:/}", description = "应用上下文路径"))
public class OpenApiConfig {

    /**
     * 为每个接口补充统一的错误响应：HTTP 状态码与 {@code ApiResponse.code} 一致，响应体引用 {@code ApiResponseVoid}。
     *
     * <p>声明来自 {@link OpenApiDocumentation.Errors} 的注解，登记在 {@code components.responses} 中复用；
     * 接口自身已声明的同码响应不会被覆盖。
     *
     * @return OpenAPI 文档定制器
     */
    @Bean
    public OpenApiCustomizer errorResponseCustomizer() {
        return openApi -> {
            if (openApi.getComponents() == null) {
                openApi.setComponents(new Components());
            }
            for (var declaration : OpenApiDocumentation.Errors.class.getAnnotation(ApiResponses.class).value()) {
                String status = declaration.responseCode();
                String componentName = "Error" + status;
                ApiResponse response = new ApiResponse().description(declaration.description());
                AnnotationsUtils.getContent(declaration.content(), new String[0], new String[0],
                    null, openApi.getComponents(), null, true).ifPresent(response::setContent);
                openApi.getComponents().addResponses(componentName, response);
                if (openApi.getPaths() != null) {
                    openApi.getPaths().values().forEach(pathItem -> pathItem.readOperations().forEach(operation -> {
                        if (!operation.getResponses().containsKey(status)) {
                            operation.getResponses().addApiResponse(status,
                                new ApiResponse().$ref("#/components/responses/" + componentName));
                        }
                    }));
                }
            }
        };
    }

    /**
     * 为第三方 MyBatis-Plus 分页对象（{@code Page<T>}）及其排序项补充字段说明。
     *
     * <p>说明来自 {@link OpenApiDocumentation} 中的注解，按字段名补充；
     * 保留第三方解析出的类型、泛型引用、访问模式及已有说明。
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
                    describe(schema, OpenApiDocumentation.OrderItemDescriptions.class);
                } else if (name.startsWith("Page") && schema.getProperties() != null
                    && schema.getProperties().containsKey("records")) {
                    describe(schema, OpenApiDocumentation.PageDescriptions.class);
                }
            });
        };
    }

    private static void describe(Schema<?> schema, Class<?> documentationType) {
        if (schema.getDescription() == null) {
            schema.setDescription(documentationType.getAnnotation(io.swagger.v3.oas.annotations.media.Schema.class)
                .description());
        }
        if (schema.getProperties() == null) {
            return;
        }
        for (Field field : documentationType.getDeclaredFields()) {
            var declaration = field.getAnnotation(io.swagger.v3.oas.annotations.media.Schema.class);
            Schema<?> property = schema.getProperties().get(field.getName());
            if (declaration != null && property != null && property.getDescription() == null) {
                property.setDescription(declaration.description());
            }
        }
    }
}
