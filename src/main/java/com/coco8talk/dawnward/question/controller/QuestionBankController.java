package com.coco8talk.dawnward.question.controller;

import cn.dev33.satoken.annotation.SaCheckRole;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.coco8talk.dawnward.common.response.ApiResponse;
import com.coco8talk.dawnward.auth.api.AuthConstant;
import com.coco8talk.dawnward.common.exception.ErrorCode;
import com.coco8talk.dawnward.question.model.dto.AddQuestionBankDTO;
import com.coco8talk.dawnward.question.model.dto.DeleteQuestionBankDTO;
import com.coco8talk.dawnward.question.model.dto.EditQuestionBankDTO;
import com.coco8talk.dawnward.question.model.dto.QueryQuestionBankDTO;
import com.coco8talk.dawnward.question.model.vo.QuestionBankDetailVO;
import com.coco8talk.dawnward.question.model.vo.QuestionBankForAdminVO;
import com.coco8talk.dawnward.question.model.vo.QuestionBankVO;
import com.coco8talk.dawnward.question.service.QuestionBankService;
import com.coco8talk.dawnward.common.util.IdUtils;
import com.coco8talk.dawnward.common.util.ObjectMyUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;
import io.swagger.v3.oas.annotations.Parameter;

/**
 * 题库控制类
 *
 * @author coco8talk
 * @since 2025/6/26 21:47
 */
@RestController
@RequestMapping("/question-banks")
@Tag(name = "题库相关接口", description = "题库的查询与分页检索，以及管理员对题库的增删改")
@Slf4j
public class QuestionBankController {
    
    private final QuestionBankService questionBankService;
    
    public QuestionBankController(QuestionBankService questionBankService) {
        this.questionBankService = questionBankService;
    }
    
    /**
     * 管理员新建题库
     *
     * @param addQuestionBankDTO 新建的题库信息
     * @return 新建题库的Id
     */
    @PostMapping("/admin")
    @Operation(operationId = "adminCreateQuestionBank",
        summary = "新建题库（管理员）", description = "管理员新建题库；返回：新建题库的Id")
    @SaCheckRole(AuthConstant.ADMIN_USER_ROLE)
    public ApiResponse<Long> adminCreateQuestionBank(@RequestBody @Valid AddQuestionBankDTO addQuestionBankDTO) {
        log.info("管理员新建题库，参数：{}", addQuestionBankDTO);
        return questionBankService.adminCreateQuestionBank(addQuestionBankDTO);
    }
    
    /**
     * 管理员删除题库
     *
     * @param deleteQuestionDTO 删除题库的条件
     * @return 删除结果，成功-true
     */
    @DeleteMapping("/admin")
    @Operation(operationId = "adminDeleteQuestionBank",
        summary = "删除题库（管理员）", description = "管理员删除题库；返回：删除结果，成功-true")
    @SaCheckRole(AuthConstant.ADMIN_USER_ROLE)
    public ApiResponse<Boolean> adminDeleteQuestionBank(@RequestBody @Valid DeleteQuestionBankDTO deleteQuestionDTO) {
        log.info("管理员删除题库，参数：{}", deleteQuestionDTO);
        return questionBankService.adminDeleteQuestionBank(deleteQuestionDTO);
    }
    
    /**
     * 管理员编辑题库（管理员）
     *
     * @param editQuestionBankDTO 需要编辑的信息
     * @return 编辑结果 成功-true
     */
    @PutMapping("/admin")
    @Operation(operationId = "editQuestionBankOnlyAdmin",
        summary = "编辑题库（管理员）", description = "管理员编辑题库（管理员）；返回：编辑结果 成功-true")
    @SaCheckRole(AuthConstant.ADMIN_USER_ROLE)
    public ApiResponse<Boolean> editQuestionBankOnlyAdmin(@RequestBody @Valid EditQuestionBankDTO editQuestionBankDTO) {
        log.info("管理员编辑题库，参数：{}", editQuestionBankDTO);
        ObjectMyUtil.throwIfAllFieldsAreEmptyOrBlank(editQuestionBankDTO, ErrorCode.BAD_REQUEST, "请输入需要编辑的信息");
        return questionBankService.adminEditQuestionBank(editQuestionBankDTO);
    }
    
    /**
     * 根据Id查询题库
     *
     * @param questionBankIdStr 题库Id（字符串形式，避免大数精度丢失）
     * @param needQueryQuestionList 是否需要题目列表
     * @return 查询结果，题库脱敏信息
     */
    @GetMapping("/{questionBankId}")
    @Operation(operationId = "queryQuestionBankById",
        summary = "查询题库", description = "根据Id查询题库；返回：查询结果，题库脱敏信息",
        responses = {
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "OK",
                useReturnTypeSchema = true),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "429", description = "题库详情回源等待超时",
                content = @Content(mediaType = "application/json", schema = @Schema(ref = "#/components/schemas/ApiResponseVoid")))
        })
    public ApiResponse<QuestionBankDetailVO> queryQuestionBankById(@Parameter(description = "题库Id（字符串形式，避免大数精度丢失）") @PathVariable("questionBankId") String questionBankIdStr,
                                                              @Parameter(description = "是否需要题目列表") @RequestParam(defaultValue = "false") Boolean needQueryQuestionList) {
        Long questionBankId = IdUtils.parseId(questionBankIdStr, "题库ID");
        log.info("查询题库，参数：questionBankId={}, needQueryQuestionList={}", questionBankId, needQueryQuestionList);
        return questionBankService.queryQuestionBankById(questionBankId, needQueryQuestionList);
    }
    
    /**
     * 管理员 分页查询 题库（管理员）
     *
     * @param queryQuestionBankDTO 查询条件
     * @return 分页查询结果
     */
    @PostMapping("/admin/search")
    @Operation(operationId = "queryPageQuestionBank",
        summary = "分页查询（管理员）", description = "管理员 分页查询 题库（管理员）；返回：分页查询结果")
    @SaCheckRole(AuthConstant.ADMIN_USER_ROLE)
    public ApiResponse<Page<QuestionBankForAdminVO>> queryPageQuestionBank(@RequestBody @Valid QueryQuestionBankDTO queryQuestionBankDTO) {
        log.info("管理员分页查询题库，参数：{}", queryQuestionBankDTO);
        return questionBankService.adminQueryPageQuestionBank(queryQuestionBankDTO);
    }
    
    /**
     * 分页查询题库（普通用户）
     *
     * @param queryQuestionBankDTO 查询条件
     * @return 分页查询结果
     */
    @PostMapping("/search")
    @Operation(operationId = "queryPageQuestionBankForUser",
        summary = "分页查询题库", description = "分页查询题库（普通用户）；返回：分页查询结果")
    public ApiResponse<Page<QuestionBankVO>> queryPageQuestionBankForUser(@RequestBody @Valid QueryQuestionBankDTO queryQuestionBankDTO) {
        log.info("分页查询题库，参数：{}", queryQuestionBankDTO);
        return questionBankService.queryPageQuestionBank(queryQuestionBankDTO);
    }

}
