package com.coco8talk.dawnward.payment.service.impl;

import cn.dev33.satoken.stp.StpUtil;
import cn.hutool.core.lang.Snowflake;
import cn.hutool.core.util.IdUtil;
import cn.hutool.core.util.StrUtil;
import com.alibaba.fastjson.JSONObject;
import com.alipay.api.AlipayApiException;
import com.alipay.api.AlipayClient;
import com.alipay.api.request.AlipayTradePagePayRequest;
import com.alipay.api.request.AlipayTradeQueryRequest;
import com.alipay.api.response.AlipayTradePagePayResponse;
import com.alipay.api.response.AlipayTradeQueryResponse;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.coco8talk.dawnward.payment.integration.AlipaySignatureVerifier;
import com.coco8talk.dawnward.payment.service.MembershipDuration;
import com.coco8talk.dawnward.payment.service.MembershipGrantService;
import com.coco8talk.dawnward.payment.service.MembershipOrderService;
import com.coco8talk.dawnward.payment.service.MembershipOrderPolicy;
import com.coco8talk.dawnward.payment.model.enums.TradeStatusEnum;
import com.coco8talk.dawnward.common.response.ApiResponse;
import com.coco8talk.dawnward.common.exception.ErrorCode;
import com.coco8talk.dawnward.common.exception.BusinessException;
import com.coco8talk.dawnward.common.exception.ThrowUtils;
import com.coco8talk.dawnward.payment.mapper.MembershipOrderMapper;
import com.coco8talk.dawnward.payment.mapper.MembershipPriceMapper;
import com.coco8talk.dawnward.payment.convert.MembershipOrderConverter;
import com.coco8talk.dawnward.payment.model.dto.MembershipOrderCreateDTO;
import com.coco8talk.dawnward.payment.model.entity.MembershipOrder;
import com.coco8talk.dawnward.payment.model.vo.MembershipOrderCreateVO;
import com.coco8talk.dawnward.payment.model.vo.MembershipOrderVO;
import com.coco8talk.dawnward.common.util.DtoValidationUtil;
import com.coco8talk.dawnward.common.util.ObjectMyUtil;
import com.coco8talk.dawnward.payment.service.MembershipGrantService.Outcome;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.log4j.Log4j2;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Map;

@Service
@Log4j2
public class MembershipOrderServiceImpl extends ServiceImpl<MembershipOrderMapper, MembershipOrder>
    implements MembershipOrderService {

    /** 支付宝 time_expire 的绝对时间格式。 */
    private static final DateTimeFormatter ALIPAY_TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /** 支付宝按 GMT+8 解释不带时区的 time_expire。 */
    private static final ZoneOffset ALIPAY_ZONE = ZoneOffset.ofHours(8);

    private final MembershipPriceMapper membershipPriceMapper;
    private final MembershipOrderMapper membershipOrderMapper;
    private final AlipayClient alipayClient;
    private final MembershipGrantService membershipGrantService;
    private final AlipaySignatureVerifier signatureVerifier;
    private final Clock clock;

    @Value("${coco8talk.snowflake.workId}")
    private long workId;

    @Value("${coco8talk.alipay.notify-url:http://localhost:8080/api/alipay/callback}")
    private String notifyUrl;
    @Value("${coco8talk.alipay.return-url:http://localhost:8080/membership/result}")
    private String returnUrl;
    @Value("${coco8talk.alipay.app-id}")
    private String appId;

    public MembershipOrderServiceImpl(MembershipPriceMapper membershipPriceMapper,
                                       MembershipOrderMapper membershipOrderMapper,
                                       AlipayClient alipayClient,
                                       MembershipGrantService membershipGrantService,
                                       AlipaySignatureVerifier signatureVerifier,
                                       Clock clock) {
        this.membershipPriceMapper = membershipPriceMapper;
        this.membershipOrderMapper = membershipOrderMapper;
        this.alipayClient = alipayClient;
        this.membershipGrantService = membershipGrantService;
        this.signatureVerifier = signatureVerifier;
        this.clock = clock;
    }

    @Override
    public ApiResponse<MembershipOrderCreateVO> createOrder(MembershipOrderCreateDTO membershipOrderCreateDTO) {
        ObjectMyUtil.throwIfAllFieldsAreEmptyOrBlank(membershipOrderCreateDTO, ErrorCode.BAD_REQUEST, "请求参数不能为空");

        Byte levelId = membershipOrderCreateDTO.getLevelId();
        String currency = membershipOrderCreateDTO.getCurrency();
        String durationType = membershipOrderCreateDTO.getDurationType();
        Integer durationValue = membershipOrderCreateDTO.getDurationValue();

        ThrowUtils.throwIfTrue(levelId == null || levelId <= 0, ErrorCode.BAD_REQUEST, "会员等级ID不能为空或小于等于0");
        ThrowUtils.throwIfTrue(StrUtil.isBlankOrUndefined(durationType), ErrorCode.BAD_REQUEST, "会员时长类型不能为空");
        ThrowUtils.throwIfTrue(durationValue == null || durationValue <= 0, ErrorCode.BAD_REQUEST, "会员时长值不能为空");

        ThrowUtils.throwIfFalse(MembershipOrderPolicy.PURCHASABLE_DURATION_TYPES.contains(durationType),
            ErrorCode.BAD_REQUEST, "不支持的会员时长类型");

        BigDecimal amount = membershipPriceMapper.selectPriceByParam(levelId, currency, durationType, durationValue);
        ThrowUtils.throwIfTrue(amount == null || amount.compareTo(BigDecimal.ZERO) <= 0, ErrorCode.BAD_REQUEST, "未找到对应的会员价格信息");

        MembershipOrder membershipOrder = MembershipOrderConverter.INSTANCE.createDtoToEntity(membershipOrderCreateDTO);
        long loginIdAsLong = StpUtil.getLoginIdAsLong();
        membershipOrder.setUserId(loginIdAsLong);
        Snowflake snowflake = IdUtil.getSnowflake(workId);
        long outOrderNoId = snowflake.nextId();
        membershipOrder.setOutOrderNo(String.valueOf(outOrderNoId));
        membershipOrder.setAmount(amount);
        membershipOrder.setPaymentStatus("PENDING");
        membershipOrder.setPaymentMethod("ALIPAY");
        LocalDateTime now = LocalDateTime.now(clock);
        membershipOrder.setCreateTime(now);
        membershipOrder.setUpdateTime(now);
        membershipOrder.setStartTime(now);
        membershipOrder.setEndTime(now.plus(
            MembershipDuration.toPeriod(durationType, durationValue)));

        int insertResult = membershipOrderMapper.insert(membershipOrder);
        ThrowUtils.throwIfTrue(insertResult <= 0, ErrorCode.INTERNAL_SERVER_ERROR, "创建会员订单失败，请稍后重试");

        MembershipOrderCreateVO vo = MembershipOrderConverter.INSTANCE.entityToCreateVo(membershipOrder);
        return ApiResponse.success(ErrorCode.OK, vo);
    }

    @Override
    public String pay(String outTradeNo) {
        ThrowUtils.throwIfTrue(StrUtil.isBlankOrUndefined(outTradeNo), ErrorCode.BAD_REQUEST, "订单号不能为空");
        MembershipOrder order = membershipOrderMapper.selectByOutTradeNo(outTradeNo);
        ThrowUtils.throwIfNull(order, ErrorCode.NOT_FOUND, "订单不存在");
        long currentUserId = StpUtil.getLoginIdAsLong();
        ThrowUtils.throwIfTrue(!order.getUserId().equals(currentUserId), ErrorCode.FORBIDDEN, "无权支付该订单");

        ThrowUtils.throwIfFalse("PENDING".equals(order.getPaymentStatus()), ErrorCode.BAD_REQUEST, "订单状态不可支付");
        LocalDateTime deadline = paymentDeadline(order);
        Duration remaining = Duration.between(LocalDateTime.now(clock), deadline);
        ThrowUtils.throwIfTrue(remaining.isNegative(), ErrorCode.BAD_REQUEST, "订单已失效，不可支付");

        AlipayTradePagePayRequest request = getAlipayTradePagePayRequest(outTradeNo, order.getAmount(), deadline);
        request.setReturnUrl(returnUrl);
        request.setNotifyUrl(notifyUrl);
        try {
            AlipayTradePagePayResponse response = alipayClient.pageExecute(request);
            return response.getBody();
        } catch (AlipayApiException e) {
            log.error("调用支付宝支付接口异常，outTradeNo：{}", outTradeNo, e);
            throw new BusinessException(ErrorCode.INTERNAL_SERVER_ERROR.getCode(), "调用支付宝支付接口异常，请稍后重试");
        }
    }

    @Override
    public String alipayCallback(HttpServletRequest request) {
        Map<String, String> params = new HashMap<>();
        request.getParameterMap().forEach((k, v) -> params.put(k, v.length > 0 ? v[0] : ""));

        if (!signatureVerifier.verify(params)) {
            log.warn("支付宝回调验签失败：{}", params.get("out_trade_no"));
            return "failure";
        }
        if (!appId.equals(params.get("app_id"))) {
            log.warn("支付宝回调app_id不匹配: expected={}, actual={}", appId, params.get("app_id"));
            return "failure";
        }
        String tradeStatus = params.get("trade_status");
        if (TradeStatusEnum.TRADE_CLOSED.getCode().equals(tradeStatus)) {
            return closeOrder(params.get("out_trade_no"));
        }
        if (!TradeStatusEnum.TRADE_SUCCESS.getCode().equals(tradeStatus)
            && !TradeStatusEnum.TRADE_FINISHED.getCode().equals(tradeStatus)) {
            return "success";
        }
        String outTradeNo = params.get("out_trade_no");
        BigDecimal notifyAmount;
        try {
            notifyAmount = new BigDecimal(params.get("total_amount"));
        } catch (RuntimeException e) {
            log.warn("回调金额无法解析 outTradeNo={} total_amount={}", outTradeNo, params.get("total_amount"));
            return "failure";
        }
        try {
            Outcome outcome = membershipGrantService.completePayment(outTradeNo, params.get("trade_no"), notifyAmount);
            return outcome == Outcome.GRANTED || outcome == Outcome.ALREADY_SETTLED ? "success" : "failure";
        } catch (RuntimeException e) {
            log.error("回调发放会员失败 outTradeNo={}", outTradeNo, e);
            return "failure";
        }
    }

    @Override
    public String handleReturn(HttpServletRequest request) {
        String outTradeNo = request.getParameter("out_trade_no");
        if (StrUtil.isBlank(outTradeNo)) {
            log.warn("同步返回缺少out_trade_no参数");
            return "参数错误";
        }

        // 本地已支付直接成功，不依赖支付宝二次查询；非 PENDING 的其他状态不查询、不发放
        MembershipOrder localOrder = membershipOrderMapper.selectByOutTradeNo(outTradeNo);
        if (localOrder != null) {
            if ("PAID".equals(localOrder.getPaymentStatus())) {
                return "success";
            }
            if (!"PENDING".equals(localOrder.getPaymentStatus())) {
                log.warn("同步返回订单状态不可支付 outTradeNo={} status={}", outTradeNo, localOrder.getPaymentStatus());
                return "订单状态异常：" + localOrder.getPaymentStatus();
            }
        }

        // 主动查询支付宝确认支付状态（在数据库事务之外）
        AlipayTradeQueryRequest queryRequest = new AlipayTradeQueryRequest();
        JSONObject queryBiz = new JSONObject();
        queryBiz.put("out_trade_no", outTradeNo);
        queryRequest.setBizContent(queryBiz.toString());
        AlipayTradeQueryResponse queryResponse;
        try {
            queryResponse = alipayClient.execute(queryRequest);
        } catch (AlipayApiException e) {
            log.error("支付宝查询接口异常 outTradeNo={}", outTradeNo, e);
            return "支付状态查询异常";
        }
        if (!queryResponse.isSuccess()) {
            log.warn("支付状态查询失败 outTradeNo={} code={} msg={}",
                outTradeNo, queryResponse.getCode(), queryResponse.getMsg());
            return "支付状态查询失败：" + queryResponse.getMsg();
        }
        String tradeStatus = queryResponse.getTradeStatus();
        if (!TradeStatusEnum.TRADE_SUCCESS.getCode().equals(tradeStatus)
            && !TradeStatusEnum.TRADE_FINISHED.getCode().equals(tradeStatus)) {
            return "订单未支付或支付处理中";
        }
        BigDecimal alipayAmount;
        try {
            alipayAmount = new BigDecimal(queryResponse.getTotalAmount());
        } catch (RuntimeException e) {
            log.warn("查询返回金额无法解析 outTradeNo={} total_amount={}", outTradeNo, queryResponse.getTotalAmount());
            return "金额校验失败";
        }
        try {
            return switch (membershipGrantService.completePayment(outTradeNo, queryResponse.getTradeNo(), alipayAmount)) {
                case GRANTED, ALREADY_SETTLED -> "success";
                case NOT_FOUND -> "订单不存在";
                case AMOUNT_MISMATCH -> "金额校验失败";
            };
        } catch (RuntimeException e) {
            log.error("同步返回发放会员失败 outTradeNo={}", outTradeNo, e);
            return "会员开通失败，请稍后重试";
        }
    }

    @Override
    public ApiResponse<Page<MembershipOrderVO>> listMyOrders(Integer current, Integer pageSize) {
        DtoValidationUtil.validatePageCurrentFormat(current);
        DtoValidationUtil.validatePageSizeFormat(pageSize);
        ThrowUtils.throwIfTrue(pageSize == null || pageSize < 1, ErrorCode.BAD_REQUEST, "单页条数不能小于1");

        long userId = StpUtil.getLoginIdAsLong();
        Page<MembershipOrder> page = this.page(new Page<>(current, pageSize),
            new LambdaQueryWrapper<MembershipOrder>()
                .eq(MembershipOrder::getUserId, userId)
                .orderByDesc(MembershipOrder::getCreateTime)
                .orderByDesc(MembershipOrder::getId));

        LocalDateTime now = LocalDateTime.now(clock);
        Page<MembershipOrderVO> voPage = new Page<>(page.getCurrent(), page.getSize(), page.getTotal());
        voPage.setRecords(page.getRecords().stream().map(order -> {
            MembershipOrderVO vo = MembershipOrderConverter.INSTANCE.entityToOrderVo(order);
            if ("PENDING".equals(order.getPaymentStatus()) && now.isAfter(paymentDeadline(order))) {
                vo.setStatus(MembershipOrderPolicy.STATUS_EXPIRED);
            }
            return vo;
        }).toList());
        return ApiResponse.success(ErrorCode.OK, voPage);
    }

    private static LocalDateTime paymentDeadline(MembershipOrder order) {
        return order.getCreateTime().plus(MembershipOrderPolicy.PAYMENT_TIMEOUT);
    }

    /** 交易关闭：仅把仍为 PENDING 的订单置 FAILED，不发放权益；重复或未知订单同样视为已处理。 */
    private String closeOrder(String outTradeNo) {
        try {
            int updated = membershipOrderMapper.markFailedIfPending(outTradeNo, LocalDateTime.now(clock));
            log.info("支付宝交易关闭 outTradeNo={} updated={}", outTradeNo, updated);
            return "success";
        } catch (RuntimeException e) {
            log.error("交易关闭处理失败 outTradeNo={}", outTradeNo, e);
            return "failure";
        }
    }

    private AlipayTradePagePayRequest getAlipayTradePagePayRequest(String outTradeNo, BigDecimal amount,
                                                                   LocalDateTime deadline) {
        AlipayTradePagePayRequest request = new AlipayTradePagePayRequest();
        JSONObject bizContent = new JSONObject();
        bizContent.put("out_trade_no", outTradeNo);
        bizContent.put("total_amount", amount);
        bizContent.put("subject", "Dawnward 会员");
        bizContent.put("product_code", "FAST_INSTANT_TRADE_PAY");
        // 绝对截止时间，避免用户保存支付表单后重新创建交易绕过本地失效；
        // deadline 是应用时钟时区下的本地时间，先还原为具体时刻再转换为支付宝的 GMT+8。
        String timeExpire = deadline.atZone(clock.getZone())
            .withZoneSameInstant(ALIPAY_ZONE)
            .format(ALIPAY_TIME_FORMAT);
        bizContent.put("time_expire", timeExpire);
        request.setReturnUrl(returnUrl);
        request.setBizContent(bizContent.toString());
        request.setNotifyUrl(notifyUrl);
        return request;
    }
}
