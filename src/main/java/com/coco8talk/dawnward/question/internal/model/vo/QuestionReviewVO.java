package com.coco8talk.dawnward.question.internal.model.vo;

import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 题目审核VO
 *
 * @author coco8talk
 * @since 2025/1/20
 */
@Schema(description = "题目审核VO")
@Data
public class QuestionReviewVO implements Serializable {
    @Serial
    private static final long serialVersionUID = 1L;
    
    /**
     * 主键ID
     */
    @Schema(description = "主键ID", type = "string")
    @JsonSerialize(using = ToStringSerializer.class)
    private Long id;
    
    /**
     * 题目ID
     */
    @Schema(description = "题目ID", type = "string")
    @JsonSerialize(using = ToStringSerializer.class)
    private Long questionId;
    
    /**
     * 题目标题
     */
    @Schema(description = "题目标题")
    private String questionTitle;
    
    /**
     * 审核人ID
     */
    @Schema(description = "审核人ID", type = "string")
    @JsonSerialize(using = ToStringSerializer.class)
    private Long reviewerId;
    
    /**
     * 审核人名称
     */
    @Schema(description = "审核人名称")
    private String reviewerName;
    
    /**
     * 审核状态 0-待审核 1-通过 2-拒绝
     */
    @Schema(description = "审核状态 0-待审核 1-通过 2-拒绝")
    private Integer reviewStatus;
    
    /**
     * 审核状态描述
     */
    @Schema(description = "审核状态描述")
    private String reviewStatusDesc;
    
    /**
     * 审核意见
     */
    @Schema(description = "审核意见")
    private String reviewMessage;
    
    /**
     * 审核时间
     */
    @Schema(description = "审核时间")
    private Date reviewTime;

    /**
     * 题目当前版本，提交审核时作为期望版本
     */
    @Schema(description = "题目当前版本，提交审核时作为期望版本")
    private Integer questionVersion;
}