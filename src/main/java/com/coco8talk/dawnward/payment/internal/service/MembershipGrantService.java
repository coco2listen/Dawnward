package com.coco8talk.dawnward.payment.internal.service;

import com.coco8talk.dawnward.payment.internal.MembershipDuration;
import com.coco8talk.dawnward.payment.internal.persistence.MembershipOrder;
import com.coco8talk.dawnward.payment.internal.persistence.MembershipOrderMapper;
import com.coco8talk.dawnward.user.api.UserApi;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 支付完成的唯一入口：异步通知与同步返回都经此发放会员。
 *
 * <p>以 {@code PENDING -> PAID} 条件更新的影响行数选出唯一发放者；订单状态与会员到期时间在同一数据库事务内更新，
 * 发放抛异常则订单状态一并回滚。仅保证数据库事务内原子，不覆盖 Redis 会话与外部支付系统。
 */
@Service
@Log4j2
public class MembershipGrantService {

    public enum Outcome { GRANTED, ALREADY_SETTLED, NOT_FOUND, AMOUNT_MISMATCH }

    private final MembershipOrderMapper membershipOrderMapper;
    private final UserApi userApi;

    public MembershipGrantService(MembershipOrderMapper membershipOrderMapper, UserApi userApi) {
        this.membershipOrderMapper = membershipOrderMapper;
        this.userApi = userApi;
    }

    @Transactional
    public Outcome completePayment(String outTradeNo, String tradeNo, BigDecimal paidAmount) {
        MembershipOrder order = membershipOrderMapper.selectByOutTradeNo(outTradeNo);
        if (order == null) {
            log.warn("支付完成未找到订单：{}", outTradeNo);
            return Outcome.NOT_FOUND;
        }
        if (paidAmount == null || order.getAmount().compareTo(paidAmount) != 0) {
            log.error("支付金额不一致 order={} paid={}", order.getAmount(), paidAmount);
            return Outcome.AMOUNT_MISMATCH;
        }
        if (membershipOrderMapper.markPaidIfPending(outTradeNo, tradeNo, LocalDateTime.now()) != 1) {
            return Outcome.ALREADY_SETTLED;
        }
        userApi.extendMembership(order.getUserId(),
            MembershipDuration.toPeriod(order.getDurationType(), order.getDurationValue()));
        log.info("会员开通成功 user={} outTradeNo={}", order.getUserId(), outTradeNo);
        return Outcome.GRANTED;
    }
}
