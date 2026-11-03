package com.coco8talk.dawnward.payment.internal.web;

import com.coco8talk.dawnward.payment.internal.model.vo.MembershipPriceVO;
import com.coco8talk.dawnward.payment.internal.service.MembershipPriceService;
import com.coco8talk.dawnward.common.exception.ErrorCode;
import com.coco8talk.dawnward.common.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 会员价格控制器
 */
@RestController
@RequestMapping("/membership")
@Tag(name = "会员价格控制器", description = "查询会员价格")
public class MembershipPriceController {

    private final MembershipPriceService membershipPriceService;

    public MembershipPriceController(MembershipPriceService membershipPriceService) {
        this.membershipPriceService = membershipPriceService;
    }

    /**
     * 查询启用的会员价格（公开接口，购买前即可查看）
     *
     * @return 启用的会员价格列表
     */
    @GetMapping("/prices")
    @Operation(operationId = "listPrices",
        summary = "查询启用的会员价格", description = "返回当前启用的会员价格，按等级、时长数值升序；无需登录")
    public ApiResponse<List<MembershipPriceVO>> listPrices() {
        return ApiResponse.success(ErrorCode.OK, membershipPriceService.listEnabledPrices());
    }
}
