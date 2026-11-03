package com.coco8talk.dawnward.payment.internal.service;

import com.coco8talk.dawnward.common.response.ApiResponse;
import com.coco8talk.dawnward.payment.internal.model.dto.MembershipOrderCreateDTO;
import com.coco8talk.dawnward.payment.internal.persistence.MembershipOrder;
import com.baomidou.mybatisplus.extension.service.IService;
import com.coco8talk.dawnward.payment.internal.model.vo.MembershipOrderCreateVO;
import com.coco8talk.dawnward.payment.internal.model.vo.MembershipOrderVO;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import jakarta.servlet.http.HttpServletRequest;

/**
 * @author coco8talk
 * @description 针对表【membership_order】的数据库操作Service
 * @createDate 2025-10-20 09:35:19
 */
public interface MembershipOrderService extends IService<MembershipOrder> {

    /**
     * 提交会员订单
     *
     * @param membershipOrderCreateDTO 会员订单创建请求参数
     * @return 会员订单创建响应视图对象
     */
    ApiResponse<MembershipOrderCreateVO> createOrder(MembershipOrderCreateDTO membershipOrderCreateDTO);

    /**
     * 支付会员订单
     *
     * @param outTradeNo 商户订单号
     * @return 支付页面链接
     */
    String pay(String outTradeNo);

    /**
     * 支付宝支付回调处理
     *
     * @param request HttpServletRequest对象，包含支付宝回调请求参数
     * @return "success" 表示处理成功，"failure" 表示处理失败
     */
    String alipayCallback(HttpServletRequest request);

    /**
     * 支付宝同步返回处理（查询支付状态并开通会员）
     *
     * @param request HttpServletRequest对象，包含支付宝同步返回参数
     * @return 处理结果描述
     */
    String handleReturn(HttpServletRequest request);

    /**
     * 分页查询当前登录用户的会员订单，按创建时间倒序（同时间按 id 倒序）。
     * 超过支付时限的待支付订单展示为 EXPIRED，数据库状态不变。
     *
     * @param current  页码，从 1 开始
     * @param pageSize 单页条数，1-20
     * @return 订单分页结果
     */
    ApiResponse<Page<MembershipOrderVO>> listMyOrders(Integer current, Integer pageSize);
}
