package com.coco8talk.dawnward.user.api;

import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;

/** 跨模块用户展示视图（公开）。镜像 UserVO 的展示字段。 */
@Schema(description = "跨模块用户展示视图（公开），镜像 UserVO 的展示字段")
public record UserView(
        @Schema(description = "用户ID", type = "string")
        @JsonSerialize(using = ToStringSerializer.class) Long id,
        @Schema(description = "用户名称") String userName,
        @Schema(description = "用户头像") String userAvatar,
        @Schema(description = "用户权限 0-管理员-admin 1-普通用户-user 2-已停用 3-封禁用户-ban") Integer userRole,
        @Schema(description = "用户简介") String userProfile,
        @Schema(description = "创建时间") LocalDateTime createTime) {
}
