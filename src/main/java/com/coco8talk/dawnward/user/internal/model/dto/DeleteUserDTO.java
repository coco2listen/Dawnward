package com.coco8talk.dawnward.user.internal.model.dto;

import jakarta.validation.constraints.Positive;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 管理员删除用户参数封装类
 *
 * @author coco8talk
 * @since 2025/6/25 17:14
 **/
@Schema(description = "管理员删除用户参数封装类")
@Data
public class DeleteUserDTO implements Serializable {
    @Serial
    private static final long serialVersionUID = 1769110400313757222L;
    
    /**
     * 用户ID
     */
    @Schema(description = "用户ID")
    @Positive(message = "请传入合法的用户")
    private Long id;
}
