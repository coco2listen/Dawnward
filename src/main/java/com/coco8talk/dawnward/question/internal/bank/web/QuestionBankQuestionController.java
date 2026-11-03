package com.coco8talk.dawnward.question.internal.bank.web;

import cn.dev33.satoken.annotation.SaCheckRole;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.coco8talk.dawnward.common.response.ApiResponse;
import com.coco8talk.dawnward.auth.api.AuthConstant;
import com.coco8talk.dawnward.question.api.QuestionForBankVO;
import com.coco8talk.dawnward.question.internal.bank.service.QuestionBankQuestionService;
import com.coco8talk.dawnward.common.util.IdUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import io.swagger.v3.oas.annotations.Parameter;

/**
 * 题库题目关联控制类
 *
 * @author coco8talk
 * @since 2025/1/20
 */
@RestController
@RequestMapping("/question-bank-relations")
@Tag(name = "题库题目关联相关接口", description = "题库中题目的查询，以及管理员批量添加、移除题目")
@Slf4j
public class QuestionBankQuestionController {
    
    private final QuestionBankQuestionService questionBankQuestionService;
    
    public QuestionBankQuestionController(QuestionBankQuestionService questionBankQuestionService) {
        this.questionBankQuestionService = questionBankQuestionService;
    }
    
        /**
     * 根据题库ID获取题目列表
     *
     * @param questionBankIdStr 题库ID（字符串形式，避免大数精度丢失）
     * @param current        当前页
     * @param pageSize       页面大小
     * @return 题目列表
     */
    @GetMapping("/banks/{questionBankId}/questions")
    @Operation(operationId = "getQuestionsByBankId",
        summary = "获取题库中的题目列表", description = "根据题库ID获取题目列表；返回：题目列表")
    public ApiResponse<Page<QuestionForBankVO>> getQuestionsByBankId(
        @Parameter(description = "题库ID（字符串形式，避免大数精度丢失）") @PathVariable("questionBankId") String questionBankIdStr,
        @Parameter(description = "当前页") @RequestParam(defaultValue = "1") Integer current,
        @Parameter(description = "页面大小") @RequestParam(defaultValue = "10") Integer pageSize) {
        Long questionBankId = IdUtils.parseId(questionBankIdStr, "题库ID");
        log.info("获取题库ID为 {} 的题目列表，当前页：{}，页面大小：{}", questionBankId, current, pageSize);
        return questionBankQuestionService.getQuestionsForBankById(questionBankId, current, pageSize);
    }

    /**
     * 批量添加题目到题库
     *
     * @param questionBankIdStr 题库ID（字符串形式，避免大数精度丢失）
     * @param questionIds    题目ID列表
     * @return 添加结果
     */
    @PostMapping("/banks/{questionBankId}/questions/batch")
    @Operation(operationId = "adminBatchAddQuestionsToBank",
        summary = "批量添加题目到题库", description = "批量添加题目到题库；返回：添加结果")
    @SaCheckRole(AuthConstant.ADMIN_USER_ROLE)
    public ApiResponse<Boolean> adminBatchAddQuestionsToBank(
        @Parameter(description = "题库ID（字符串形式，避免大数精度丢失）") @PathVariable("questionBankId") String questionBankIdStr,
        @RequestBody List<Long> questionIds) {
        Long questionBankId = IdUtils.parseId(questionBankIdStr, "题库ID");
        log.info("批量添加题目到题库，题库ID：{}，题目ID列表：{}", questionBankId, questionIds);
        return questionBankQuestionService.adminBatchAddQuestionsToBank(questionBankId, questionIds);
    }

    /**
     * 批量从题库移除题目
     *
     * @param questionBankIdStr 题库ID（字符串形式，避免大数精度丢失）
     * @param questionIds    题目ID列表
     * @return 移除结果
     */
    @DeleteMapping("/banks/{questionBankId}/questions/batch")
    @Operation(operationId = "adminBatchRemoveQuestionsFromBank",
        summary = "批量从题库移除题目", description = "批量从题库移除题目；返回：移除结果")
    @SaCheckRole(AuthConstant.ADMIN_USER_ROLE)
    public ApiResponse<Boolean> adminBatchRemoveQuestionsFromBank(
        @Parameter(description = "题库ID（字符串形式，避免大数精度丢失）") @PathVariable("questionBankId") String questionBankIdStr,
        @RequestBody List<Long> questionIds) {
        Long questionBankId = IdUtils.parseId(questionBankIdStr, "题库ID");
        log.info("批量从题库移除题目，题库ID：{}，题目ID列表：{}", questionBankId, questionIds);
        return questionBankQuestionService.adminBatchRemoveQuestionsFromBank(questionBankId, questionIds);
    }
} 