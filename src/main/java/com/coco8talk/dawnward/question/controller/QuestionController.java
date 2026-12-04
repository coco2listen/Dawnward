package com.coco8talk.dawnward.question.controller;

import cn.dev33.satoken.annotation.SaCheckRole;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.coco8talk.dawnward.common.response.ApiResponse;
import com.coco8talk.dawnward.auth.api.AuthConstant;
import com.coco8talk.dawnward.question.model.dto.CreateQuestionDTO;
import com.coco8talk.dawnward.question.model.dto.DeleteQuestionDTO;
import com.coco8talk.dawnward.question.model.dto.EditQuestionDTO;
import com.coco8talk.dawnward.question.model.dto.QueryQuestionDTO;
import com.coco8talk.dawnward.question.model.vo.QuestionForAdminVO;
import com.coco8talk.dawnward.question.model.vo.QuestionVO;
import com.coco8talk.dawnward.question.service.QuestionService;
import com.coco8talk.dawnward.common.util.IdUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import io.swagger.v3.oas.annotations.Parameter;

/**
 * 题目控制类
 *
 * @author coco8talk
 * @since 2025/6/27 16:58
 */
@RestController
@RequestMapping("/questions")
@Tag(name = "题目相关接口", description = "题目的创建、编辑、删除与查询，包含普通用户与管理员视图")
@Slf4j
public class QuestionController {
    
    private final QuestionService questionService;
    
    public QuestionController(QuestionService questionService) {
        this.questionService = questionService;
    }
    
    /**
     * 新建题目（管理员）
     *
     * @param createQuestionDTO 新建的题目信息
     * @return 新建题目的Id
     */
    @PostMapping("/admin")
    @Operation(operationId = "adminCreateQuestion",
        summary = "新建题目（管理员）", description = "新建题目（管理员）；返回：新建题目的Id")
    @SaCheckRole(AuthConstant.ADMIN_USER_ROLE)
    public ApiResponse<Long> adminCreateQuestion(@RequestBody @Valid CreateQuestionDTO createQuestionDTO) {
        log.info("管理员创建题目，参数：{}", createQuestionDTO);
        return questionService.adminCreateQuestion(createQuestionDTO);
    }
    
    /**
     * 删除题目（管理员）
     *
     * @param deleteQuestionDTO 题目Id封装类
     * @return 删除结果
     */
    @DeleteMapping("/admin")
    @Operation(operationId = "adminDeleteQuestion",
        summary = "删除题目（管理员）", description = "删除题目（管理员）；返回：删除结果")
    @SaCheckRole(AuthConstant.ADMIN_USER_ROLE)
    public ApiResponse<Void> adminDeleteQuestion(@RequestBody @Valid DeleteQuestionDTO deleteQuestionDTO) {
        log.info("管理员删除题目，参数：{}", deleteQuestionDTO);
        return questionService.adminDeleteQuestion(deleteQuestionDTO);
    }
    
    /**
     * 管理员批量删除题目
     *
     * @param questionIds 题目Id列表
     * @return 删除结果
     */
    @DeleteMapping("/admin/batch")
    @Operation(operationId = "adminBatchDeleteQuestion",
        summary = "批量删除（管理员）", description = "管理员批量删除题目；返回：删除结果")
    @SaCheckRole(AuthConstant.ADMIN_USER_ROLE)
    public ApiResponse<Void> adminBatchDeleteQuestion(@RequestBody List<Long> questionIds) {
        log.info("管理员批量删除题目，参数：{}", questionIds);
        return questionService.adminBatchDeleteQuestion(questionIds);
    }
    
    /**
     * 编辑题目信息（管理员）
     *
     * @param editQuestionDTO 编辑信息参数封装类
     * @return 编辑结果
     */
    @PutMapping("/admin")
    @Operation(operationId = "adminEditQuestion",
        summary = "编辑题目（管理员）", description = "编辑题目信息（管理员）；返回：编辑结果")
    @SaCheckRole(AuthConstant.ADMIN_USER_ROLE)
    public ApiResponse<Boolean> adminEditQuestion(@RequestBody @Valid EditQuestionDTO editQuestionDTO) {
        log.info("管理员编辑题目，参数：{}", editQuestionDTO);
        return questionService.adminEditQuestion(editQuestionDTO);
    }
    
    /**
     * 分页查询题目（管理员）
     *
     * @param queryQuestionDTO 查询条件
     * @return 查询结果
     */
    @PostMapping("/admin/search")
    @Operation(operationId = "adminQueryQuestionPage",
        summary = "分页查询（管理员）", description = "分页查询题目（管理员）；返回：查询结果")
    @SaCheckRole(AuthConstant.ADMIN_USER_ROLE)
    public ApiResponse<Page<QuestionForAdminVO>> adminQueryQuestionPage(@RequestBody @Valid QueryQuestionDTO queryQuestionDTO) {
        log.info("管理员分页查询题目，参数：{}", queryQuestionDTO);
        return questionService.adminQueryQuestionPage(queryQuestionDTO);
    }
    
    // ==================== 普通用户接口 ====================
    
    /**
     * 用户创建题目
     *
     * @param createQuestionDTO 创建题目信息
     * @return 创建结果
     */
    @PostMapping("")
    @Operation(operationId = "createQuestion",
        summary = "创建题目", description = "用户创建题目；返回：创建结果")
    public ApiResponse<Long> createQuestion(@RequestBody @Valid CreateQuestionDTO createQuestionDTO) {
        log.info("用户创建题目，参数：{}", createQuestionDTO);
        return questionService.createQuestion(createQuestionDTO);
    }
    
    /**
     * 用户删除自己的题目
     *
     * @param deleteQuestionDTO 删除信息
     * @return 删除结果
     */
    @DeleteMapping("")
    @Operation(operationId = "deleteQuestion",
        summary = "删除题目", description = "用户删除自己的题目；返回：删除结果")
    public ApiResponse<Void> deleteQuestion(@RequestBody @Valid DeleteQuestionDTO deleteQuestionDTO) {
        log.info("用户删除题目，参数：{}", deleteQuestionDTO);
        return questionService.deleteQuestion(deleteQuestionDTO);
    }
    
    /**
     * 用户编辑自己的题目
     *
     * @param editQuestionDTO 编辑信息
     * @return 编辑结果
     */
    @PutMapping("")
    @Operation(operationId = "editQuestion",
        summary = "编辑题目", description = "用户编辑自己的题目；返回：编辑结果")
    public ApiResponse<Boolean> editQuestion(@RequestBody @Valid EditQuestionDTO editQuestionDTO) {
        log.info("用户编辑题目，参数：{}", editQuestionDTO);
        return questionService.editQuestion(editQuestionDTO);
    }
    
    /**
     * 根据Id查询题目
     *
     * @param idStr 题目Id（字符串形式，避免大数精度丢失）
     * @return 脱敏的题目信息
     */
    @GetMapping("/{id}")
    @Operation(operationId = "queryQuestionById",
        summary = "查询题目", description = "根据Id查询题目；返回：脱敏的题目信息",
        responses = {
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "OK",
                useReturnTypeSchema = true),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "429", description = "题目详情回源等待超时",
                content = @Content(mediaType = "application/json", schema = @Schema(ref = "#/components/schemas/ApiResponseVoid")))
        })
    public ApiResponse<QuestionVO> queryQuestionById(@Parameter(description = "题目Id（字符串形式，避免大数精度丢失）") @PathVariable("id") String idStr) {
        Long id = IdUtils.parseId(idStr, "题目ID");
        log.info("查询题目，题目ID：{}", id);
        return questionService.queryQuestionById(id);
    }
    
    /**
     * 分页查询题目（普通用户）
     *
     * @param queryQuestionDTO 查询条件封装类
     * @return 查询结果
     */
    @PostMapping("/search")
    @Operation(operationId = "queryQuestionPage",
        summary = "分页查询题目", description = "分页查询题目（普通用户）；返回：查询结果")
    public ApiResponse<Page<QuestionVO>> queryQuestionPage(@RequestBody @Valid QueryQuestionDTO queryQuestionDTO) {
        log.info("分页查询题目，参数：{}", queryQuestionDTO);
        return questionService.queryQuestionPage(queryQuestionDTO);
    }
}
