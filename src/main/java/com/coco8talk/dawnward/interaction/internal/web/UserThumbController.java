package com.coco8talk.dawnward.interaction.internal.web;

import com.coco8talk.dawnward.common.response.ApiResponse;
import com.coco8talk.dawnward.interaction.internal.service.UserThumbService;
import com.coco8talk.dawnward.common.util.IdUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;
import io.swagger.v3.oas.annotations.Parameter;

/**
 * 用户点赞控制类
 *
 * @author coco8talk
 * @since 2025/1/20
 */
@RestController
@RequestMapping("/thumbs")
@Tag(name = "用户点赞相关接口", description = "题目的点赞、取消点赞，以及点赞状态与点赞数查询")
@Slf4j
public class UserThumbController {
    
    private final UserThumbService userThumbService;
    
    public UserThumbController(UserThumbService userThumbService) {
        this.userThumbService = userThumbService;
    }
    
        /**
     * 点赞题目
     *
     * @param questionIdStr 题目ID（字符串形式，避免大数精度丢失）
     * @return 点赞结果
     */
    @PostMapping("/questions/{questionId}")
    @Operation(operationId = "thumbQuestion",
        summary = "点赞题目", description = "点赞题目；返回：点赞结果")
    public ApiResponse<Boolean> thumbQuestion(@Parameter(description = "题目ID（字符串形式，避免大数精度丢失）") @PathVariable("questionId") String questionIdStr) {
        Long questionId = IdUtils.parseId(questionIdStr, "题目ID");
        log.info("用户点赞题目，questionId: {}", questionId);
        return userThumbService.thumbQuestion(questionId);
    }

    /**
     * 取消点赞题目
     *
     * @param questionIdStr 题目ID（字符串形式，避免大数精度丢失）
     * @return 取消点赞结果
     */
    @DeleteMapping("/questions/{questionId}")
    @Operation(operationId = "unThumbQuestion",
        summary = "取消点赞题目", description = "取消点赞题目；返回：取消点赞结果")
    public ApiResponse<Boolean> unThumbQuestion(@Parameter(description = "题目ID（字符串形式，避免大数精度丢失）") @PathVariable("questionId") String questionIdStr) {
        Long questionId = IdUtils.parseId(questionIdStr, "题目ID");
        log.info("用户取消点赞题目，questionId: {}", questionId);
        return userThumbService.unThumbQuestion(questionId);
    }

    /**
     * 检查用户是否已点赞题目
     *
     * @param questionIdStr 题目ID（字符串形式，避免大数精度丢失）
     * @return 是否已点赞
     */
    @GetMapping("/questions/{questionId}/status")
    @Operation(operationId = "hasThumbQuestion",
        summary = "检查是否已点赞题目", description = "检查用户是否已点赞题目；返回：是否已点赞")
    public ApiResponse<Boolean> hasThumbQuestion(@Parameter(description = "题目ID（字符串形式，避免大数精度丢失）") @PathVariable("questionId") String questionIdStr) {
        Long questionId = IdUtils.parseId(questionIdStr, "题目ID");
        log.info("检查用户是否已点赞题目，questionId: {}", questionId);
        return userThumbService.hasThumbQuestion(questionId);
    }

    /**
     * 获取题目的点赞数
     *
     * @param questionIdStr 题目ID（字符串形式，避免大数精度丢失）
     * @return 点赞数
     */
    @GetMapping("/questions/{questionId}/count")
    @Operation(operationId = "getQuestionThumbCount",
        summary = "获取题目点赞数", description = "获取题目的点赞数；返回：点赞数")
    public ApiResponse<Integer> getQuestionThumbCount(@Parameter(description = "题目ID（字符串形式，避免大数精度丢失）") @PathVariable("questionId") String questionIdStr) {
        Long questionId = IdUtils.parseId(questionIdStr, "题目ID");
        log.info("获取题目点赞数，questionId: {}", questionId);
        return userThumbService.getQuestionThumbCount(questionId);
    }
} 