package com.coco8talk.dawnward.user.internal.model.vo;

import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import lombok.Data;

import java.time.LocalDateTime;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 用户登录返回数据封装类
 * @author coco8talk
 * @since 2025/6/23 1:08
 **/
@Schema(description = "用户登录返回数据封装类")
@Data
public class LoginUserVO {
    /**
     * 用户ID
     */
    @Schema(description = "用户ID", type = "string")
    @JsonSerialize(using = ToStringSerializer.class)
    private Long id;
    
    /**
     * 用户账号
     */
    @Schema(description = "用户账号")
    private String userAccount;
    
    /**
     * 用户头像
     */
    @Schema(description = "用户头像")
    private String userAvatar;
    
    /**
     * 用户权限 0-管理员-admin 1-普通用户-user 2-已停用 3-封禁用户-ban
     */
    @Schema(description = "用户权限 0-管理员-admin 1-普通用户-user 2-已停用 3-封禁用户-ban")
    private Integer userRole;
    
    /**
     * 用户简介
     */
    @Schema(description = "用户简介")
    private String userProfile;
    
    /**
     * 手机号
     */
    @Schema(description = "手机号")
    private String phoneNumber;
    
    /**
     * 邮箱
     */
    @Schema(description = "邮箱")
    private String email;
    
    /**
     * 年级（1-小学 2-初中 3-高中 4-大一 5-大二 6-大三 7-大四 8-硕士 9-博士）
     */
    @Schema(description = "年级（1-小学 2-初中 3-高中 4-大一 5-大二 6-大三 7-大四 8-硕士 9-博士）")
    private Integer grade;
    
    /**
     * 工作经验
     */
    @Schema(description = "工作经验")
    private String workExperience;
    
    /**
     * 擅长方向
     */
    @Schema(description = "擅长方向")
    private String expertiseDirection;
    
    /**
     * 会员到期时间，从未购买过会员时为空
     */
    @Schema(description = "会员到期时间，从未购买过会员时为空")
    private LocalDateTime vipExpireTime;

    /**
     * 当前是否为有效会员
     */
    @Schema(description = "当前是否为有效会员：会员到期时间晚于当前时间且角色不是封禁用户；管理员不因角色自动成为有效会员")
    private Boolean validMember;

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
}
