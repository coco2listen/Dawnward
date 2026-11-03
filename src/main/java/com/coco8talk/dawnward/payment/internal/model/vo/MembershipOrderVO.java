package com.coco8talk.dawnward.payment.internal.model.vo;

import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 我的会员订单 VO
 *
 * @author coco8talk
 */
@Schema(description = "我的会员订单 VO")
@Data
public class MembershipOrderVO {

    /** 订单ID。 */
    @Schema(description = "订单ID", type = "string")
    @JsonSerialize(using = ToStringSerializer.class)
    private Long id;
    /** 商户订单号。 */
    @Schema(description = "商户订单号（outTradeNo）")
    private String outTradeNo;
    /** 订单状态。 */
    @Schema(description = "订单状态：PENDING 待支付、PAID 已支付、FAILED 支付失败（含交易关闭）、REFUNDED 已退款、"
        + "EXPIRED 已失效（待支付且超过支付时限，仅查询时按时间展示，数据库仍为 PENDING）")
    private String status;
    /** 订单金额。 */
    @Schema(description = "订单金额")
    private BigDecimal amount;
    /** 货币类型。 */
    @Schema(description = "货币代码，ISO 4217")
    private String currency;
    /** 时长类型。 */
    @Schema(description = "时长类型：MONTH/QUARTER/YEAR")
    private String durationType;
    /** 时长数值。 */
    @Schema(description = "时长数值：1（月）、3（季）、12（年）")
    private Integer durationValue;
    /** 支付方式。 */
    @Schema(description = "支付方式")
    private String paymentMethod;
    /** 订单创建时间。 */
    @Schema(description = "订单创建时间")
    private LocalDateTime createTime;
}
