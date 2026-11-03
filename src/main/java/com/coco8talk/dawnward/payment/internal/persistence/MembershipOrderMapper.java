package com.coco8talk.dawnward.payment.internal.persistence;

import com.coco8talk.dawnward.payment.internal.persistence.MembershipOrder;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;

/**
 * @author coco8talk
 * @description 针对表【membership_order】的数据库操作Mapper
 * @createDate 2025-10-20 09:35:19
 * @Entity com.coco8talk.dawnward.payment.internal.persistence.MembershipOrder
 */
public interface MembershipOrderMapper extends BaseMapper<MembershipOrder> {
    
    /**
     * 根据商户订单号查询订单金额
     *
     * @param outTradeNo 商户订单号
     * @return 订单金额
     */
    @Select("SELECT * FROM membership_order WHERE out_order_no = #{outTradeNo}")
    MembershipOrder selectByOutTradeNo(String outTradeNo);

    /**
     * 查询用户当前有效的已支付会员订单。
     * 条件：userId、payment_status='PAID'、当前时间在 start_time ~ end_time 区间内。
     *
     * @param userId 用户 ID
     * @return 有效会员订单，无则返回 null
     */
    @Select("SELECT * FROM membership_order WHERE user_id = #{userId} AND payment_status = 'PAID' AND start_time <= NOW() AND end_time >= NOW() ORDER BY end_time DESC LIMIT 1")
    MembershipOrder selectActivePaidByUserId(@Param("userId") Long userId);

    /**
     * 仅当订单仍为 PENDING 时置为 PAID。影响行数 1 的调用方是唯一的发放者，0 表示已被处理或状态不符。
     *
     * @return 影响行数
     */
    @Update("UPDATE membership_order SET payment_status = 'PAID', order_no = #{orderNo}, updated_at = #{updatedAt} "
        + "WHERE out_order_no = #{outOrderNo} AND payment_status = 'PENDING'")
    int markPaidIfPending(@Param("outOrderNo") String outOrderNo,
                          @Param("orderNo") String orderNo,
                          @Param("updatedAt") LocalDateTime updatedAt);

    /**
     * 仅当订单仍为 PENDING 时置为 FAILED（交易关闭）。已支付等其他状态不会被覆盖。
     *
     * @return 影响行数
     */
    @Update("UPDATE membership_order SET payment_status = 'FAILED', updated_at = #{updatedAt} "
        + "WHERE out_order_no = #{outOrderNo} AND payment_status = 'PENDING'")
    int markFailedIfPending(@Param("outOrderNo") String outOrderNo,
                            @Param("updatedAt") LocalDateTime updatedAt);
}
