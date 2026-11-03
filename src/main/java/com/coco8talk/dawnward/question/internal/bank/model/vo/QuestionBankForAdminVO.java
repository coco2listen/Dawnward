package com.coco8talk.dawnward.question.internal.bank.model.vo;

import com.coco8talk.dawnward.user.api.UserView;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import lombok.Data;

import java.time.LocalDateTime;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 题库管理员视图脱敏信息返回封装类
 *
 * @author coco8talk
 * @since 2025/1/14 15:30
 **/
@Schema(description = "题库管理员视图脱敏信息返回封装类")
@Data
public class QuestionBankForAdminVO {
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
    private Long createUserId;
    
    /**
     * 题库描述
     */
    @Schema(description = "题库描述")
    private String description;
    
    /**
     * 题目数量
     */
    @Schema(description = "题目数量")
    private Integer questionCount;
    
    /**
     * 创建时间
     */
    @Schema(description = "创建时间")
    private LocalDateTime createTime;
    
    /**
     * 编辑时间
     */
    @Schema(description = "编辑时间")
    private LocalDateTime editTime;
    
    /**
     * 更新时间
     */
    @Schema(description = "更新时间")
    private LocalDateTime updateTime;
    
    /**
     * 创建用户脱敏信息
     */
    @Schema(description = "创建用户脱敏信息")
    private UserView createUser;
}