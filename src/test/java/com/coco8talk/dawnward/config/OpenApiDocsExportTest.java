package com.coco8talk.dawnward.config;

import com.coco8talk.dawnward.AbstractIntegrationTest;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * OpenAPI 契约集成测试：通过 HTTP 比较运行时文档与已提交的契约，并校验全部控制器。
 *
 * <p>{@code docs/api/openapi.json} 是只读基线，运行时文档导出到 {@code target/openapi/openapi.json}。
 * 契约变化时先报告 JSON Pointer 差异，再由开发者审查并显式更新基线，避免测试覆盖后掩盖信息丢失。
 *
 * <p>通过 HTTP 访问真实端口：{@link TestRestTemplate} 会自动带上 {@code server.servlet.context-path}（{@code /api}）。
 */
class OpenApiDocsExportTest extends AbstractIntegrationTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final Path CONTRACT_FILE = Path.of("docs", "api", "openapi.json");

    private static final Path EXPORT_FILE = Path.of("target", "openapi", "openapi.json");

    /** 全部控制器的 {@code @RequestMapping} 基路径（{@code /user} 由 UserController 与 UserSignInController 共用）。 */
    private static final List<String> CONTROLLER_BASE_PATHS = List.of(
        "/alipay", "/membership", "/avatar", "/user", "/covers", "/question-banks", "/question-bank-relations",
        "/questions", "/question-reviews", "/favourites", "/thumbs");

    @Autowired
    TestRestTemplate restTemplate;

    @Autowired
    WebApplicationContext applicationContext;

    @Test
    void apiDocs_returns200_coversAllControllers_andExportsContract() throws IOException {
        JsonNode baseline = MAPPER.readTree(Files.readString(CONTRACT_FILE, StandardCharsets.UTF_8));
        ResponseEntity<String> response = restTemplate.getForEntity("/v3/api-docs", String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode runtimeDoc = MAPPER.readTree(response.getBody());
        exportAndVerify(runtimeDoc);
        List<String> differences = new ArrayList<>();
        collectDifferences("", baseline, runtimeDoc, differences);
        assertThat(differences).as("运行时文档与契约基线的 JSON Pointer 差异").isEmpty();
        assertThat(runtimeDoc.path("openapi").asText()).startsWith("3.");
        for (JsonNode ref : runtimeDoc.findValues("$ref")) {
            assertThat(ref.asText()).startsWith("#/");
            assertThat(runtimeDoc.at(ref.asText().substring(1)).isMissingNode())
                .as("引用 %s 应存在", ref.asText()).isFalse();
        }

        assertMetadata(runtimeDoc);
        assertCoversAllControllers(runtimeDoc);
        assertEveryOperationAndSchemaIsDocumented(runtimeDoc);
        assertEveryOperationDescribesErrorResponses(runtimeDoc);
    }

    /** 对象忽略键顺序；数组保留顺序，缺失、类型和值的差异均报告到具体路径。 */
    private static void collectDifferences(String pointer, JsonNode expected, JsonNode actual,
                                           List<String> differences) {
        if (expected.equals(actual)) {
            return;
        }
        if (expected.isObject() && actual.isObject()) {
            Set<String> fields = new TreeSet<>();
            expected.fieldNames().forEachRemaining(fields::add);
            actual.fieldNames().forEachRemaining(fields::add);
            for (String field : fields) {
                String escaped = field.replace("~", "~0").replace("/", "~1");
                collectDifferences(pointer + "/" + escaped, expected.path(field), actual.path(field), differences);
            }
        } else if (expected.isArray() && actual.isArray()) {
            for (int i = 0; i < Math.max(expected.size(), actual.size()); i++) {
                collectDifferences(pointer + "/" + i, expected.path(i), actual.path(i), differences);
            }
        } else {
            differences.add(pointer + ": expected=" + expected + ", actual=" + actual);
        }
    }

    private static void assertMetadata(JsonNode doc) {
        assertThat(doc.at("/info/title").asText()).isEqualTo("Dawnward API");
        // 版本由 Maven 资源过滤写入，必须是真实版本号而不是未替换的 @project.version@
        assertThat(doc.at("/info/version").asText()).isEqualTo("0.0.1-SNAPSHOT");
        assertThat(doc.at("/info/description").asText()).isNotBlank();
        assertThat(doc.at("/servers/0/url").asText()).isEqualTo("/api");
    }

    private void assertCoversAllControllers(JsonNode doc) {
        JsonNode paths = doc.path("paths");

        for (String basePath : CONTROLLER_BASE_PATHS) {
            assertThat(paths.fieldNames())
                .as("paths 中应包含控制器基路径 %s", basePath)
                .toIterable()
                .anyMatch(path -> path.equals(basePath) || path.startsWith(basePath + "/"));
        }

        // 以运行时的 HandlerMapping 为准：每个项目控制器的每个「路径 + HTTP 方法」都必须出现在文档中
        RequestMappingHandlerMapping mapping = applicationContext.getBean("requestMappingHandlerMapping",
            RequestMappingHandlerMapping.class);
        List<String> missing = new ArrayList<>();
        int checked = 0;
        for (Map.Entry<RequestMappingInfo, HandlerMethod> entry : mapping.getHandlerMethods().entrySet()) {
            Class<?> beanType = entry.getValue().getBeanType();
            if (!beanType.isAnnotationPresent(RestController.class)
                || !beanType.getPackageName().startsWith("com.coco8talk.dawnward")) {
                continue;
            }
            Set<String> patterns = entry.getKey().getPathPatternsCondition().getPatternValues();
            for (String pattern : patterns) {
                for (var method : entry.getKey().getMethodsCondition().getMethods()) {
                    checked++;
                    if (!paths.path(pattern).has(method.name().toLowerCase(Locale.ROOT))) {
                        missing.add(method + " " + pattern + " (" + beanType.getSimpleName() + ")");
                    }
                }
            }
        }
        assertThat(checked).as("应至少扫描到若干控制器接口").isGreaterThan(40);
        assertThat(missing).as("文档缺失的控制器接口").isEmpty();
    }

    /** 所有接口都有 summary/description；项目内所有 Schema 及其字段都有 description。 */
    private static void assertEveryOperationAndSchemaIsDocumented(JsonNode doc) {
        List<String> problems = new ArrayList<>();
        Set<String> httpMethods = Set.of("get", "post", "put", "delete", "patch");
        doc.path("paths").fields().forEachRemaining(pathEntry ->
            pathEntry.getValue().fields().forEachRemaining(opEntry -> {
                if (!httpMethods.contains(opEntry.getKey())) {
                    return;
                }
                String id = opEntry.getKey().toUpperCase(Locale.ROOT) + " " + pathEntry.getKey();
                JsonNode op = opEntry.getValue();
                if (op.path("summary").asText().isBlank()) {
                    problems.add(id + " 缺少 summary");
                }
                if (op.path("description").asText().isBlank()) {
                    problems.add(id + " 缺少 description");
                }
                for (JsonNode param : op.path("parameters")) {
                    if (param.path("description").asText().isBlank()) {
                        problems.add(id + " 参数 " + param.path("name").asText() + " 缺少 description");
                    }
                }
            }));

        Iterator<Map.Entry<String, JsonNode>> schemas = doc.at("/components/schemas").fields();
        while (schemas.hasNext()) {
            Map.Entry<String, JsonNode> schema = schemas.next();
            if (schema.getValue().path("description").asText().isBlank()) {
                problems.add("Schema " + schema.getKey() + " 缺少 description");
            }
            schema.getValue().path("properties").fields().forEachRemaining(prop -> {
                if (prop.getValue().path("description").asText().isBlank()
                    && prop.getValue().path("$ref").isMissingNode()) {
                    problems.add("Schema " + schema.getKey() + "." + prop.getKey() + " 缺少 description");
                }
            });
        }
        assertThat(problems).as("缺少说明的接口或字段").isEmpty();
    }

    /** 每个接口都描述 400/401/403/404/409/500 错误响应：说明非空，响应体指向 ApiResponse 封装。 */
    private static void assertEveryOperationDescribesErrorResponses(JsonNode doc) {
        List<String> problems = new ArrayList<>();
        Set<String> httpMethods = Set.of("get", "post", "put", "delete", "patch");
        doc.path("paths").fields().forEachRemaining(pathEntry ->
            pathEntry.getValue().fields().forEachRemaining(opEntry -> {
                if (!httpMethods.contains(opEntry.getKey())) {
                    return;
                }
                String id = opEntry.getKey().toUpperCase(Locale.ROOT) + " " + pathEntry.getKey();
                for (String status : List.of("400", "401", "403", "404", "409", "500")) {
                    JsonNode response = resolveResponse(doc, opEntry.getValue().path("responses").path(status));
                    if (response.isMissingNode()) {
                        problems.add(id + " 缺少 " + status + " 响应");
                        continue;
                    }
                    if (response.path("description").asText().isBlank()) {
                        problems.add(id + " 的 " + status + " 响应缺少 description");
                    }
                    if (!response.at("/content/application~1json/schema/$ref").asText()
                        .equals("#/components/schemas/ApiResponseVoid")) {
                        problems.add(id + " 的 " + status + " 响应体未指向 ApiResponseVoid");
                    }
                }
            }));
        assertThat(problems).as("缺失或不完整的错误响应").isEmpty();
        assertThat(doc.at("/components/schemas/ApiResponseVoid/properties/code").isMissingNode()).isFalse();
    }

    private static JsonNode resolveResponse(JsonNode doc, JsonNode response) {
        String ref = response.path("$ref").asText();
        return ref.isEmpty() ? response : doc.at(ref.substring(1));
    }

    private static void exportAndVerify(JsonNode runtimeDoc) throws IOException {
        Files.createDirectories(EXPORT_FILE.getParent());
        String pretty = MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(runtimeDoc) + "\n";
        Files.writeString(EXPORT_FILE, pretty, StandardCharsets.UTF_8);

        JsonNode exported = MAPPER.readTree(Files.readString(EXPORT_FILE, StandardCharsets.UTF_8));
        assertThat(exported).as("导出的 target/openapi/openapi.json 应与运行时文档一致").isEqualTo(runtimeDoc);
        Set<String> exportedPaths = new TreeSet<>();
        exported.path("paths").fieldNames().forEachRemaining(exportedPaths::add);
        assertThat(exportedPaths).isNotEmpty();
    }
}
