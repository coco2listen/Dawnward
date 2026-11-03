package com.coco8talk.dawnward.payment.internal.model.dto;

import lombok.Data;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 会员订单创建请求 DTO
 *
 * @author coco8talk
 */
@Schema(description = "会员订单创建请求 DTO")
@Data
public class MembershipOrderCreateDTO {
    
    /**
     * 会员等级ID
     */
    @Schema(description = "会员等级ID")
    private Byte levelId;
    
    /**
     * 时长类型：MONTH/QUARTER/YEAR（TRIAL 不可下单）
     */
    @Schema(description = "时长类型：MONTH/QUARTER/YEAR（TRIAL 不可下单）")
    private String durationType;
    
    /**
     * 时长数值：1, 3, 12 等
     */
    @Schema(description = "时长数值：1, 3, 12 等")
    private Integer durationValue;
    
    /**
     * 货币类型，默认 CNY
     */
    @Schema(description = "货币类型，默认 CNY")
    private String currency;
}