package com.coco8talk.dawnward.payment.internal.model.vo;

import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;

/**
 * 启用中的会员价格 VO
 *
 * @author coco8talk
 */
@Schema(description = "启用中的会员价格 VO")
@Data
public class MembershipPriceVO {

    /** 价格ID。 */
    @Schema(description = "价格ID", type = "string")
    @JsonSerialize(using = ToStringSerializer.class)
    private Long id;
    /** 会员等级ID。 */
    @Schema(description = "会员等级ID（1:基础, 2:高级, 3:企业；权益相同）")
    private Integer levelId;
    /** 时长类型。 */
    @Schema(description = "时长类型：MONTH/QUARTER/YEAR")
    private String durationType;
    /** 时长数值。 */
    @Schema(description = "时长数值：1（月）、3（季）、12（年）")
    private Integer durationValue;
    /** 货币代码。 */
    @Schema(description = "货币代码，ISO 4217")
    private String currency;
    /** 定价金额。 */
    @Schema(description = "定价金额")
    private BigDecimal amount;
}
