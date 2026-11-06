package com.coco8talk.dawnward.common.exception;

import com.coco8talk.dawnward.AbstractIntegrationTest;
import com.coco8talk.dawnward.question.mapper.QuestionMapper;
import com.coco8talk.dawnward.question.model.entity.Question;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 业务代码未就地处理的唯一键冲突映射为 HTTP 409，与 {@code ApiResponse.code} 一致（ADR 0001），响应不暴露 SQL 与约束名。
 *
 * <p>业务接口在写入前都会查重，唯一键冲突只会在并发竞态中出现，用并发请求复现不稳定。
 * 这里由测试控制器向真实数据库连续写入两道同名题目，第二次写入稳定触发 {@code uk_title_deleted}，
 * 异常经 MyBatis 的异常转换到达全局处理器，覆盖与线上竞态相同的处理链路。
 *
 * <p>测试控制器只通过 {@link Import} 注册在本类的独立测试上下文中，不会进入其它测试共享的上下文，
 * 因此不影响 {@code OpenApiDocsExportTest} 对控制器与导出契约的校验。
 */
@AutoConfigureMockMvc
@Import(DuplicateKeyHttpStatusTest.DuplicateWritingControllerConfig.class)
class DuplicateKeyHttpStatusTest extends AbstractIntegrationTest {

    @Autowired
    MockMvc mockMvc;

    @Test
    void uniqueKeyViolation_returns409WithCode409_withoutLeakingSqlOrConstraintName() throws Exception {
        mockMvc.perform(post("/test-support/duplicate-question-title"))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value(409))
            .andExpect(jsonPath("$.message").value("数据已存在，请检查后重试"))
            .andExpect(content().string(not(containsString("uk_title_deleted"))))
            .andExpect(content().string(not(containsString("Duplicate entry"))))
            .andExpect(content().string(not(containsString("INSERT"))));
    }

    @TestConfiguration
    static class DuplicateWritingControllerConfig {
        @Bean
        DuplicateWritingController duplicateWritingController(QuestionMapper questionMapper) {
            return new DuplicateWritingController(questionMapper);
        }
    }

    @RestController
    static class DuplicateWritingController {
        private final QuestionMapper questionMapper;

        DuplicateWritingController(QuestionMapper questionMapper) {
            this.questionMapper = questionMapper;
        }

        @PostMapping("/test-support/duplicate-question-title")
        void insertSameTitleTwice() {
            String title = "dup-" + UUID.randomUUID();
            questionMapper.insert(question(title));
            questionMapper.insert(question(title));
        }

        private static Question question(String title) {
            Question question = new Question();
            question.setTitle(title);
            question.setContent("content");
            question.setAnswer("answer");
            question.setCreateUserId(1L);
            return question;
        }
    }
}
