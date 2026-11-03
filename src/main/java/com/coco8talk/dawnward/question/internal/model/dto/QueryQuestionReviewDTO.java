package com.coco8talk.dawnward.question.internal.model.dto;

import com.coco8talk.dawnward.question.internal.QuestionReviewConstant;
import com.coco8talk.dawnward.shared.dto.BaseQueryDTO;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 查询审核记录DTO
 *
 * @author coco8talk
 * @since 2025/1/20
 */
@Schema(description = "查询审核记录DTO")
@Data
@EqualsAndHashCode(callSuper = true)
public class QueryQuestionReviewDTO extends BaseQueryDTO {
    /**
     * 审核记录ID
     */
    @Schema(description = "审核记录ID")
    @Min(value = 0, message = "请输入正确的审核记录Id")
    private Long id;
    
    /**
     * 题目ID
     */
    @Schema(description = "题目ID")
    @Min(value = 0, message = "请输入正确的题目Id")
    private Long questionId;
    
    /**
     * 审核人ID
     */
    @Schema(description = "审核人ID")
    @Min(value = 0, message = "请输入正确的审核人Id")
    private Long reviewerId;
    
    /**
     * 审核结果 1-通过 2-拒绝（审核记录只记录完成的审核决定）
     */
    @Schema(description = "审核结果 1-通过 2-拒绝")
    @Min(value = QuestionReviewConstant.REVIEW_STATUS_APPROVED, message = "请正确输入审核状态")
    @Max(value = QuestionReviewConstant.REVIEW_STATUS_REJECTED, message = "请正确输入审核状态")
    private Integer reviewStatus;
    
    /**
     * 审核开始时间
     */
    @Schema(description = "审核开始时间")
    private LocalDateTime reviewStartTime;
    
    /**
     * 审核结束时间
     */
    @Schema(description = "审核结束时间")
    private LocalDateTime reviewEndTime;
} 