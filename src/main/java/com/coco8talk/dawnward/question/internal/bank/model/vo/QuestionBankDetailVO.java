package com.coco8talk.dawnward.question.internal.bank.model.vo;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.coco8talk.dawnward.question.api.QuestionForBankVO;
import com.coco8talk.dawnward.user.api.UserView;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import lombok.Data;

import java.time.LocalDateTime;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 题库表脱敏详细信息返回封装类
 *
 * @author coco8talk
 * @since 2025/6/26 21:37
 **/
@Schema(description = "题库表脱敏详细信息返回封装类")
@Data
public class QuestionBankDetailVO {
    
    /**
     * 题库ID
     */
    @Schema(description = "题库ID", type = "string")
    @JsonSerialize(using = ToStringSerializer.class)
    private Long id;
    
    /**
     * 题库名称
     */
    @Schema(description = "题库名称")
    private String title;
    
    /**
     * 题库图片
     */
    @Schema(description = "题库图片")
    private String picture;
    
    /**
     * 创建用户ID
     */
    @Schema(description = "创建用户ID", type = "string")
    @JsonSerialize(using = ToStringSerializer.class)
    private Long userId;
    
    /**
     * 题库描述
     */
    @Schema(description = "题库描述")
    private String description;
    
    /**
     * 创建时间
     */
    @Schema(description = "创建时间")
    private LocalDateTime createTime;
    
    /**
     * 更新时间
     */
    @Schema(description = "更新时间")
    private LocalDateTime updateTime;
    
    /**
     * 创建用户信息
     */
    @Schema(description = "创建用户信息")
    private UserView userVO;
    
    /**
     * 分页题目脱敏信息
     */
    @Schema(description = "分页题目脱敏信息")
    private Page<QuestionForBankVO> questionPageVO;
}
