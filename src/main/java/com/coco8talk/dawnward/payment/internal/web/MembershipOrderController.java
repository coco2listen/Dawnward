package com.coco8talk.dawnward.payment.internal.web;

import cn.dev33.satoken.annotation.SaCheckLogin;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.coco8talk.dawnward.payment.internal.model.vo.MembershipOrderVO;
import com.coco8talk.dawnward.payment.internal.service.MembershipOrderService;
import com.coco8talk.dawnward.common.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 我的会员订单控制器
 */
@RestController
@RequestMapping("/membership")
@Tag(name = "会员订单控制器", description = "查询当前用户的会员订单")
public class MembershipOrderController {

    private final MembershipOrderService membershipOrderService;

    public MembershipOrderController(MembershipOrderService membershipOrderService) {
        this.membershipOrderService = membershipOrderService;
    }

    /**
     * 分页查询当前登录用户的会员订单
     *
     * @param current  页码，从 1 开始，默认 1
     * @param pageSize 单页条数，默认 10，最大 20
     * @return 订单分页结果
     */
    @GetMapping("/orders")
    @SaCheckLogin
    @Operation(operationId = "listMyOrders",
        summary = "分页查询我的会员订单",
        description = "仅返回当前登录用户的订单，按创建时间倒序（同时间按订单ID倒序）；"
            + "待支付且超过支付时限的订单状态展示为 EXPIRED（数据库不变）；需要登录")
    public ApiResponse<Page<MembershipOrderVO>> listMyOrders(
        @Parameter(description = "页码，从 1 开始，默认 1") @RequestParam(defaultValue = "1") Integer current,
        @Parameter(description = "单页条数，默认 10，最大 20") @RequestParam(defaultValue = "10") Integer pageSize) {
        return membershipOrderService.listMyOrders(current, pageSize);
    }
}
