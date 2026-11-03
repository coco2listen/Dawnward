package com.coco8talk.dawnward.question.internal.bank.web;

import com.coco8talk.dawnward.common.response.ApiResponse;
import com.coco8talk.dawnward.question.internal.bank.service.CoverImageService;
import com.coco8talk.dawnward.common.util.IdUtils;
import cn.dev33.satoken.annotation.SaCheckRole;
import com.coco8talk.dawnward.auth.api.AuthConstant;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;

/**
 * 题库封面图片生成接口。
 * 支持为单个题库或所有题库生成文字封面并上传至腾讯云 COS。
 *
 * @author coco8talk
 */
@RestController
@RequestMapping("/covers")
@Tag(name = "题库封面图片生成接口", description = "为单个题库或所有题库生成文字封面并上传至腾讯云 COS，仅管理员可用")
@Slf4j
public class CoverImageController {

    private final CoverImageService coverImageService;

    public CoverImageController(CoverImageService coverImageService) {
        this.coverImageService = coverImageService;
    }

    /**
     * 为指定题库生成封面图片。
     */
    @PostMapping("/question-bank/{id}")
    @Operation(operationId = "generateBankCover",
        summary = "为指定题库生成封面图片", description = "为指定题库生成封面图片并上传至腾讯云 COS；返回：封面图片结果")
    @SaCheckRole(AuthConstant.ADMIN_USER_ROLE)
    public ApiResponse<String> generateBankCover(@Parameter(description = "题库ID（字符串形式，避免大数精度丢失）") @PathVariable("id") String idStr) {
        Long id = IdUtils.parseId(idStr, "题库ID");
        log.info("请求为题库 [{}] 生成封面图片", id);
        return coverImageService.generateAndSave(id);
    }

    /**
     * 批量为没有封面的题库生成封面图片。
     */
    @PostMapping("/question-bank/batch")
    @Operation(operationId = "generateAllBankCovers",
        summary = "批量为没有封面的题库生成封面图片", description = "仅为没有封面的题库批量生成封面图片，不覆盖已有封面；返回：处理的题库数量")
    @SaCheckRole(AuthConstant.ADMIN_USER_ROLE)
    public ApiResponse<Integer> generateAllBankCovers() {
        log.info("请求批量为没有封面的题库生成封面图片");
        return coverImageService.generateForAllBanks();
    }
}
