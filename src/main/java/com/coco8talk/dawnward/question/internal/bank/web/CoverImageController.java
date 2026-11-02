package com.coco8talk.dawnward.question.internal.bank.web;

import com.coco8talk.dawnward.shared.Result;
import com.coco8talk.dawnward.question.internal.bank.service.CoverImageService;
import com.coco8talk.dawnward.shared.util.IdUtils;
import cn.dev33.satoken.annotation.SaCheckRole;
import com.coco8talk.dawnward.auth.AuthConstant;
import io.swagger.v3.oas.annotations.Operation;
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
@Tag(name = "题库封面图片生成接口")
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
    @Operation(summary = "为指定题库生成封面图片")
    @SaCheckRole(AuthConstant.ADMIN_USER_ROLE)
    public Result<String> generateBankCover(@PathVariable("id") String idStr) {
        Long id = IdUtils.parseId(idStr, "题库ID");
        log.info("请求为题库 [{}] 生成封面图片", id);
        return coverImageService.generateAndSave(id);
    }

    /**
     * 批量为所有题库生成封面图片。
     */
    @PostMapping("/question-bank/batch")
    @Operation(summary = "批量为所有题库生成封面图片")
    @SaCheckRole(AuthConstant.ADMIN_USER_ROLE)
    public Result<Integer> generateAllBankCovers() {
        log.info("请求批量为所有题库生成封面图片");
        return coverImageService.generateForAllBanks();
    }
}
