package com.coco8talk.dawnward.common.exception;

import com.coco8talk.dawnward.AbstractIntegrationTest;
import com.coco8talk.dawnward.common.exception.BusinessException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 码值为 500 的 {@link BusinessException} 同样映射为 HTTP 500（ADR 0001）。
 *
 * <p>测试控制器只通过 {@link Import} 注册在本类的独立测试上下文中，不会进入其它测试共享的上下文，
 * 因此不影响 {@code OpenApiDocsExportTest} 对控制器与导出契约的校验。
 */
@AutoConfigureMockMvc
@Import(BusinessExceptionHttpStatusTest.ThrowingControllerConfig.class)
class BusinessExceptionHttpStatusTest extends AbstractIntegrationTest {

    @Autowired
    MockMvc mockMvc;

    @Test
    void bizExceptionWithCode500_returns500WithCode500() throws Exception {
        mockMvc.perform(get("/test-support/biz-exception-500"))
            .andExpect(status().isInternalServerError())
            .andExpect(jsonPath("$.code").value(500))
            .andExpect(jsonPath("$.message").value("测试用 500 业务异常"));
    }

    @TestConfiguration
    static class ThrowingControllerConfig {
        @Bean
        ThrowingController throwingController() {
            return new ThrowingController();
        }
    }

    @RestController
    static class ThrowingController {
        @GetMapping("/test-support/biz-exception-500")
        String throwBusinessException() {
            throw new BusinessException(500, "测试用 500 业务异常");
        }
    }
}
