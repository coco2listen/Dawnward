package com.coco8talk.dawnward.interaction.internal.web;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.coco8talk.dawnward.common.response.ApiResponse;
import com.coco8talk.dawnward.question.api.QuestionForBankVO;
import com.coco8talk.dawnward.interaction.internal.service.UserFavouriteService;
import com.coco8talk.dawnward.common.util.IdUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;
import io.swagger.v3.oas.annotations.Parameter;

/**
 * 题目收藏控制类
 *
 * @author coco8talk
 * @since 2025/1/20
 */
@RestController
@RequestMapping("/favourites")
@Tag(name = "用户收藏相关接口", description = "题目的收藏、取消收藏、收藏状态与收藏数查询，以及我的收藏列表")
@Slf4j
public class UserFavouriteController {
    
    private final UserFavouriteService userFavouriteService;
    
    public UserFavouriteController(UserFavouriteService userFavouriteService) {
        this.userFavouriteService = userFavouriteService;
    }
    
        /**
     * 收藏题目
     *
     * @param questionIdStr 题目ID（字符串形式，避免大数精度丢失）
     * @return 收藏结果
     */
    @PostMapping("/questions/{questionId}")
    @Operation(operationId = "favouriteQuestion",
        summary = "收藏题目", description = "收藏题目；返回：收藏结果")
    public ApiResponse<Boolean> favouriteQuestion(@Parameter(description = "题目ID（字符串形式，避免大数精度丢失）") @PathVariable("questionId") String questionIdStr) {
        Long questionId = IdUtils.parseId(questionIdStr, "题目ID");
        log.info("收藏题目，题目ID: {}", questionId);
        return userFavouriteService.favouriteQuestion(questionId);
    }

    /**
     * 取消收藏题目
     *
     * @param questionIdStr 题目ID（字符串形式，避免大数精度丢失）
     * @return 取消收藏结果
     */
    @DeleteMapping("/questions/{questionId}")
    @Operation(operationId = "unFavouriteQuestion",
        summary = "取消收藏题目", description = "取消收藏题目；返回：取消收藏结果")
    public ApiResponse<Boolean> unFavouriteQuestion(@Parameter(description = "题目ID（字符串形式，避免大数精度丢失）") @PathVariable("questionId") String questionIdStr) {
        Long questionId = IdUtils.parseId(questionIdStr, "题目ID");
        log.info("取消收藏题目，题目ID: {}", questionId);
        return userFavouriteService.unFavouriteQuestion(questionId);
    }
    
    /**
     * 检查用户是否已收藏题目
     *
     * @param questionIdStr 题目ID（字符串形式，避免大数精度丢失）
     * @return 是否已收藏
     */
    @GetMapping("/questions/{questionId}/status")
    @Operation(operationId = "hasFavouriteQuestion",
        summary = "检查是否已收藏题目", description = "检查用户是否已收藏题目；返回：是否已收藏")
    public ApiResponse<Boolean> hasFavouriteQuestion(@Parameter(description = "题目ID（字符串形式，避免大数精度丢失）") @PathVariable("questionId") String questionIdStr) {
        Long questionId = IdUtils.parseId(questionIdStr, "题目ID");
        log.info("检查是否已收藏题目，题目ID: {}", questionId);
        return userFavouriteService.hasFavouriteQuestion(questionId);
    }
    
    /**
     * 获取题目的收藏数
     *
     * @param questionIdStr 题目ID（字符串形式，避免大数精度丢失）
     * @return 收藏数
     */
    @GetMapping("/questions/{questionId}/count")
    @Operation(operationId = "getQuestionFavourCount",
        summary = "获取题目收藏数", description = "获取题目的收藏数；返回：收藏数")
    public ApiResponse<Integer> getQuestionFavourCount(@Parameter(description = "题目ID（字符串形式，避免大数精度丢失）") @PathVariable("questionId") String questionIdStr) {
        Long questionId = IdUtils.parseId(questionIdStr, "题目ID");
        log.info("获取题目收藏数，题目ID: {}", questionId);
        return userFavouriteService.getQuestionFavourCount(questionId);
    }
    
    /**
     * 获取用户收藏的题目列表
     *
     * @param current  当前页
     * @param pageSize 页面大小
     * @return 收藏的题目列表
     */
    @GetMapping("/my")
    @Operation(operationId = "getUserFavouriteQuestions",
        summary = "获取我的收藏列表", description = "获取用户收藏的题目列表；返回：收藏的题目列表")
    public ApiResponse<Page<QuestionForBankVO>> getUserFavouriteQuestions(
        @Parameter(description = "当前页") @RequestParam(defaultValue = "1") Integer current,
        @Parameter(description = "页面大小") @RequestParam(defaultValue = "10") Integer pageSize) {
        log.info("获取用户收藏的题目列表，当前页: {}, 页面大小: {}", current, pageSize);
        return userFavouriteService.getUserFavouriteQuestions(current, pageSize);
    }
} 