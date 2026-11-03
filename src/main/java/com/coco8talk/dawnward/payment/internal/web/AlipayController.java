package com.coco8talk.dawnward.payment.internal.web;

import cn.dev33.satoken.stp.StpUtil;
import com.coco8talk.dawnward.common.response.ApiResponse;
import com.coco8talk.dawnward.common.exception.ErrorCode;
import com.coco8talk.dawnward.common.exception.ThrowUtils;
import com.coco8talk.dawnward.payment.internal.model.dto.MembershipOrderCreateDTO;
import com.coco8talk.dawnward.payment.internal.model.vo.MembershipOrderCreateVO;
import com.coco8talk.dawnward.payment.internal.service.MembershipOrderService;
import com.coco8talk.dawnward.common.util.ObjectMyUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.log4j.Log4j2;
import org.springframework.web.bind.annotation.*;
import io.swagger.v3.oas.annotations.Parameter;

/**
 * Alipay Trade Page Pay Controller
 *
 * @author coco8talk
 * @since 2025/10/20 10:00
 */
@RestController
@RequestMapping("/alipay")
@Log4j2
@Tag(name = "支付宝支付控制器", description = "处理与支付宝支付相关的请求")
public class AlipayController {
    
    private final MembershipOrderService membershipOrderService;
    
    public AlipayController(MembershipOrderService membershipOrderService) {
        this.membershipOrderService = membershipOrderService;
    }
    
    /**
     * 提交会员订单
     *
     * @param membershipOrderCreateDTO 会员订单创建请求参数
     * @return 会员订单创建响应视图对象
     */
    @PostMapping("/submit")
    @Operation(operationId = "createOrder",
        summary = "提交会员订单", description = "用户提交会员订单以进行支付")
    public ApiResponse<MembershipOrderCreateVO> createOrder(@RequestBody MembershipOrderCreateDTO membershipOrderCreateDTO) {
        ObjectMyUtil.throwIfAllFieldsAreEmptyOrBlank(membershipOrderCreateDTO, ErrorCode.BAD_REQUEST, "请求参数不能为空");
        boolean login = StpUtil.isLogin();
        ThrowUtils.throwIfFalse(login, ErrorCode.UNAUTHORIZED, "用户未登录");
        return membershipOrderService.createOrder(membershipOrderCreateDTO);
    }
    
    /**
     * 支付会员订单
     *
     * @param outTradeNo 商户订单号
     * @return 支付页面链接
     */
    @GetMapping(value = "/pay/{outTradeNo}", produces = "text/html;charset=UTF-8")
    @Operation(operationId = "pay",
        summary = "支付会员订单", description = "用户支付已创建的会员订单")
    public String pay(@Parameter(description = "商户订单号") @PathVariable(value = "outTradeNo") String outTradeNo){
        boolean login = StpUtil.isLogin();
        ThrowUtils.throwIfFalse(login, ErrorCode.UNAUTHORIZED, "用户未登录");
        return membershipOrderService.pay(outTradeNo);
    }
    
    /**
     * 支付宝支付回调处理
     *
     * @param request HttpServletRequest对象，包含支付宝回调请求参数
     * @return 处理结果，true表示成功，false表示失败
     */
    @PostMapping("/callback")
    @Operation(operationId = "alipayCallback",
        summary = "支付宝异步回调", description = "支付宝支付回调处理；返回：处理结果，true表示成功，false表示失败")
    public String alipayCallback(HttpServletRequest request) {
        ThrowUtils.throwIfNull(request, ErrorCode.BAD_REQUEST, "请求不能为空");
        return membershipOrderService.alipayCallback(request);
    }

    /**
     * 支付宝同步返回处理（支付完成后浏览器跳转回调）
     *
     * @param request HttpServletRequest对象，包含支付宝同步返回参数
     * @return 处理结果
     */
    @GetMapping("/return")
    @Operation(operationId = "alipayReturn",
        summary = "支付宝同步返回", description = "支付宝同步返回处理（支付完成后浏览器跳转回调）；返回：处理结果")
    public String alipayReturn(HttpServletRequest request) {
        ThrowUtils.throwIfNull(request, ErrorCode.BAD_REQUEST, "请求不能为空");
        String result = membershipOrderService.handleReturn(request);
        if ("success".equals(result)) {
            return "<html><body><script>window.location.href='/';</script><p>支付成功，正在跳转...</p></body></html>";
        }
        return "<html><body><h2>支付确认失败</h2><p>" + result + "</p></body></html>";
    }
}
