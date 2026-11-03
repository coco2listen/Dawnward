package com.coco8talk.dawnward.payment.internal;

import java.time.Duration;
import java.util.Set;

/** 会员订单规则：支付时限与可下单的时长类型。 */
public final class MembershipOrderPolicy {
    private MembershipOrderPolicy() {}

    /** 待支付订单的支付时限：查询时据此把超时的 PENDING 展示为已失效，不改写数据库。 */
    public static final Duration PAYMENT_TIMEOUT = Duration.ofMinutes(30);

    /** 允许下单的时长类型；TRIAL 为系统赠送，不可购买。 */
    public static final Set<String> PURCHASABLE_DURATION_TYPES = Set.of("MONTH", "QUARTER", "YEAR");

    /** 查询时展示的失效状态，仅用于展示，不写入数据库。 */
    public static final String STATUS_EXPIRED = "EXPIRED";
}
