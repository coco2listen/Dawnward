package com.coco8talk.dawnward.question.internal.bank.model.dto;

import jakarta.validation.constraints.Positive;
import lombok.Data;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 创建 题库-题目 关联参数封装类
 *
 * @author coco8talk
 * @since 2025/6/28 17:26
 **/
@Schema(description = "创建 题库-题目 关联参数封装类")
@Data
public class CreateQbqDTO {
    /**
     * 题库ID
     */
    @Schema(description = "题库ID")
    @Positive(message = "请传入合法的题库Id")
    private Long questionBankId;
    
    /**
     * 题目ID
     */
    @Schema(description = "题目ID")
    @Positive(message = "请传入合法的题目Id")
    private Long questionId;
    
    /**
     * 创建用户的Id
     */
    @Schema(description = "创建用户的Id")
    @Positive(message = "请传入合法的用户Id")
    private Long createUserId;
}
