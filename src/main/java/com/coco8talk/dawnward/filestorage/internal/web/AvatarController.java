package com.coco8talk.dawnward.filestorage.internal.web;

import com.coco8talk.dawnward.common.response.ApiResponse;
import com.coco8talk.dawnward.filestorage.internal.service.AvatarService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.log4j.Log4j2;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * @author coco8talk
 * @since 2025/10/16 20:43
 **/
@RestController
@RequestMapping("/avatar")
@Log4j2
@Tag(name = "头像上传相关接口", description = "获取腾讯云 COS 头像上传凭证并确认上传结果")
public class AvatarController {
    
    private final AvatarService avatarService;
    
    public AvatarController(AvatarService avatarService) {
        this.avatarService = avatarService;
    }
    
    @GetMapping("/getAvatarCredentials")
    @Operation(operationId = "getAvatarCredentials",
        summary = "获取头像上传凭证", description = "根据文件名获取头像上传到腾讯云 COS 所需的临时凭证")
    public ApiResponse<Map<String, Object>> getAvatarCredentials(@Parameter(description = "待上传的头像文件名") @RequestParam String filename) {
        return avatarService.getAvatarCredentials(filename);
    }
    
    @GetMapping("/confirmAvatarUpload")
    @Operation(operationId = "confirmAvatarUpload",
        summary = "确认头像上传", description = "确认头像上传完成，将头像地址保存到用户信息；返回：头像地址")
    public ApiResponse<String> confirmAvatarUpload() {
        return avatarService.confirmAvatarUpload();
    }
    
}
