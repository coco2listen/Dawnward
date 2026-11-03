package com.coco8talk.dawnward.filestorage.internal.service;

import cn.hutool.core.util.StrUtil;
import com.coco8talk.dawnward.common.response.ApiResponse;
import com.coco8talk.dawnward.common.exception.ErrorCode;
import com.coco8talk.dawnward.common.exception.ThrowUtils;
import com.coco8talk.dawnward.user.api.UserApi;
import com.coco8talk.dawnward.user.api.UserView;
import com.coco8talk.dawnward.user.api.UserDeletionCleaner;
import com.coco8talk.dawnward.filestorage.internal.service.AvatarService;
import com.coco8talk.dawnward.filestorage.internal.AvatarCredentials;
import com.coco8talk.dawnward.filestorage.internal.GetCredentialsConfigService;
import com.coco8talk.dawnward.filestorage.internal.GetKeyService;
import com.qcloud.cos.COSClient;
import lombok.extern.log4j.Log4j2;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.Map;

/**
 * @author coco8talk
 * @since 2025/10/16 22:05
 **/
@Service
@Log4j2
public class AvatarServiceImpl implements AvatarService, UserDeletionCleaner {
    
    private final AvatarCredentials avatarCredentials;
    private final UserApi userApi;
    private final GetKeyService getKeyService;
    private final GetCredentialsConfigService getCredentialsConfigService;
    private final COSClient cosClient;

    @Value("${coco8talk.tencent.cos.bucketName}")
    private String bucketName;
    @Value("${coco8talk.tencent.cos.region}")
    private String region;

    public AvatarServiceImpl(AvatarCredentials avatarCredentials, UserApi userApi, GetKeyService getKeyService, GetCredentialsConfigService getCredentialsConfigService, COSClient cosClient) {
        this.avatarCredentials = avatarCredentials;
        this.userApi = userApi;
        this.getKeyService = getKeyService;
        this.getCredentialsConfigService = getCredentialsConfigService;
        this.cosClient = cosClient;
    }
    
    @Override
    public ApiResponse<Map<String, Object>> getAvatarCredentials(String filename) {
        Map<String, Object> credentials = avatarCredentials.getAvatarCredentials(filename);
        return ApiResponse.success(ErrorCode.OK, credentials);
    }
    
    @Override
    public ApiResponse<String> confirmAvatarUpload() {
        String avatarCosKey = getKeyService.generateAvatarCosKey();
        Long userId = Long.valueOf(avatarCosKey);
        UserView userInfo = userApi.getById(userId);
        ThrowUtils.throwIfNull(userInfo, ErrorCode.NOT_FOUND, "用户不存在");
        String avatarUrl = StrUtil.format(
            "https://{}.cos.{}.myqcloud.com/{}",
            bucketName, region, avatarCosKey
        );

        userApi.updateAvatar(userId, avatarUrl);
        return ApiResponse.success(ErrorCode.OK, avatarUrl);
    }
    
    @Override
    public ApiResponse<Void> deleteAvatar(String avatarCosKey) {
        
        boolean avatarExist = cosClient.doesObjectExist(bucketName, avatarCosKey);
        if (!avatarExist) {
            log.info("avatar is not exist: {}", avatarCosKey);
        }
        cosClient.deleteObject(bucketName, avatarCosKey);
        return ApiResponse.success(ErrorCode.OK);
    }

    @Override
    public void onUserDeleted(Long userId) {
        deleteAvatar(String.valueOf(userId));
    }
}
