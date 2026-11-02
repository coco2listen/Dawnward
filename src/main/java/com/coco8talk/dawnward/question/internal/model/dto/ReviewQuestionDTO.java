package com.coco8talk.dawnward.question.internal.model.dto;

import com.coco8talk.dawnward.question.internal.QuestionReviewConstant;
import jakarta.validation.constraints.*;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 审核题目DTO
 *
 * @author coco8talk
 * @since 2025/1/20
 */
@Schema(description = "审核题目DTO")
@Data
public class ReviewQuestionDTO implements Serializable {
    @Serial
    private static final long serialVersionUID = 1L;
    
    /**
     * 题目ID
     */
    @Schema(description = "题目ID")
    @NotNull(message = "题目ID不能为空")
    @Positive(message = "题目ID必须为正数")
    private Long questionId;
    
    /**
     * 审核期望版本
     */
    @Schema(description = "审核期望版本，取自管理端审核相关接口返回的题目版本；与当前版本不一致时返回 409")
    @NotNull(message = "题目版本不能为空")
    @Min(value = 1, message = "题目版本必须为正数")
    private Integer version;

    /**
     * 审核动作 1-通过 2-拒绝
     */
    @Schema(description = "审核动作 1-通过 2-拒绝")
    @NotNull(message = "审核状态不能为空")
    @Min(value = QuestionReviewConstant.REVIEW_STATUS_APPROVED, message = "审核动作只能为通过或拒绝")
    @Max(value = QuestionReviewConstant.REVIEW_STATUS_REJECTED, message = "审核动作只能为通过或拒绝")
    private Integer reviewStatus;
    
    /**
     * 审核意见
     */
    @Schema(description = "审核意见")
    @Size(max = QuestionReviewConstant.REVIEW_MESSAGE_MAX_LENGTH,
        message = "审核意见长度不可超过" + QuestionReviewConstant.REVIEW_MESSAGE_MAX_LENGTH + "个字符")
    private String reviewMessage;
} 