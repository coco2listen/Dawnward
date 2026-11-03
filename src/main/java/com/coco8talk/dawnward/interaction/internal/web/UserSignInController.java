package com.coco8talk.dawnward.interaction.internal.web;

import com.coco8talk.dawnward.common.response.ApiResponse;
import com.coco8talk.dawnward.interaction.internal.service.UserSignInService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 用户签到功能控制类
 *
 * @author coco8talk
 * @since 2025/7/8 20:23
 **/
@Slf4j
@RestController
@RequestMapping("/user")
@Tag(name = "用户签到功能相关接口", description = "用户每日签到，以及连续天数、当月天数与签到记录查询")
public class UserSignInController {
    
    private final UserSignInService userSignInService;
    
    public UserSignInController(UserSignInService userSignInService) {
        this.userSignInService = userSignInService;
    }
    
    /**
     * 用户签到接口
     *
     * @return ApiResponse<Boolean> 签到结果 true-表示今日首次签到成功 false-表示今日已经签过到了
     */
    @PostMapping("/add/sign_in")
    @Operation(operationId = "signIn",
        summary = "用户签到", description = "用户签到接口")
    public ApiResponse<Boolean> signIn() {
        log.info("执行用户签到操作");
        return userSignInService.signIn();
    }
    
    /**
     * 获取连续签到天数
     *
     * @return ApiResponse<Integer> 连续签到天数
     */
    @GetMapping("/get/continuous_sign_in_days")
    @Operation(operationId = "getContinuousSignInDays",
        summary = "连续天数", description = "获取用户连续签到天数接口")
    public ApiResponse<Integer> getContinuousSignInDays() {
        log.info("获取用户连续签到天数");
        return userSignInService.getContinuousSignInDays();
    }
    
    /**
     * 检查今天是否已经签到
     *
     * @return ApiResponse<Boolean> true-表示今日已签到 false-表示今日未签到
     */
    @GetMapping("/check/today_sign_in")
    @Operation(operationId = "checkTodaySignIn",
        summary = "检查今日签到", description = "检查用户今天是否已经签到接口")
    public ApiResponse<Boolean> checkTodaySignIn() {
        log.info("检查用户今天是否已经签到");
        return userSignInService.checkTodaySignIn();
    }
    
    /**
     * 获取当前月签到天数
     *
     * @return ApiResponse<Integer> 当前月签到天数
     */
    @GetMapping("/get/current_month_sign_in_days")
    @Operation(operationId = "getCurrentMonthSignInDays",
        summary = "获取当前月签到天数", description = "获取用户当前月份签到天数接口")
    public ApiResponse<Integer> getCurrentMonthSignInDays() {
        log.info("获取用户当前月份签到天数");
        return userSignInService.getCurrentMonthSignInDays();
    }
    
    /**
     * 获取具体某一年某一月的签到记录
     *
     * @param year  年份条件，不传默认当前年份
     * @param month 月份条件，不传默认当前月份
     * @return 签到记录列表（月内天数数组，如：[1, 5, 10, 15]）
     */
    @GetMapping("/get/user_sign_in_records")
    @Operation(operationId = "getUserSignInRecords",
        summary = "获取用户签到记录", description = "获取用户签到记录接口")
    public ApiResponse<List<Integer>> getUserSignInRecords(
        @Parameter(description = "年份，不传默认当前年份") @RequestParam(value = "year", required = false) Integer year,
        @Parameter(description = "月份，不传默认当前月份") @RequestParam(value = "month", required = false) Integer month) {
        log.info("获取用户签到记录，年份：{}，月份：{}", year, month);
        return userSignInService.getUserSignInRecords(year, month);
    }
}

























































