package com.coco8talk.dawnward.user.internal.model.vo;

import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import lombok.Data;

import java.time.LocalDateTime;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 用户脱敏信息返回封装类
 *
 * @author coco8talk
 * @since 2025/6/24 17:13
 **/
@Schema(description = "用户脱敏信息返回封装类")
@Data
public class UserVO {
    /**
     * 用户ID
     */
    @Schema(description = "用户ID", type = "string")
    @JsonSerialize(using = ToStringSerializer.class)
    private Long id;
    
    /**
     * 用户名称
     */
    @Schema(description = "用户名称")
    private String userName;
    
    /**
     * 用户头像
     */
    @Schema(description = "用户头像")
    private String userAvatar;
    
    /**
     * 用户权限 0-管理员-admin 1-普通用户-user 2-VIP用户 3-封禁用户-ban
     */
    @Schema(description = "用户权限 0-管理员-admin 1-普通用户-user 2-VIP用户 3-封禁用户-ban")
    private Integer userRole;
    
    /**
     * 用户简介
     */
    @Schema(description = "用户简介")
    private String userProfile;
    
    /**
     * 创建时间
     */
    @Schema(description = "创建时间")
    private LocalDateTime createTime;
    
}
