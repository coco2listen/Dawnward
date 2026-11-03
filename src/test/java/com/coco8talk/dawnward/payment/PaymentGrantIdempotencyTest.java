package com.coco8talk.dawnward.payment;

import com.alipay.api.AlipayApiException;
import com.alipay.api.AlipayClient;
import com.alipay.api.request.AlipayTradeQueryRequest;
import com.alipay.api.response.AlipayTradeQueryResponse;
import com.coco8talk.dawnward.AbstractIntegrationTest;
import com.coco8talk.dawnward.auth.api.UserRoleEnums;
import com.coco8talk.dawnward.payment.internal.AlipaySignatureVerifier;
import com.coco8talk.dawnward.payment.internal.persistence.MembershipOrder;
import com.coco8talk.dawnward.payment.internal.persistence.MembershipOrderMapper;
import com.coco8talk.dawnward.payment.internal.persistence.MembershipPrice;
import com.coco8talk.dawnward.payment.internal.persistence.MembershipPriceMapper;
import com.coco8talk.dawnward.user.api.UserApi;
import com.coco8talk.dawnward.user.internal.persistence.User;
import com.coco8talk.dawnward.user.internal.persistence.UserMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.Period;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 支付完成唯一发放与并发续费：异步通知与同步返回共用同一个支付完成操作。
 *
 * <p>全程走 HTTP，用 mapper 断言数据库最终状态。验签与支付宝客户端用替换 Bean 控制，
 * {@link UserApi} 用 {@link SpyBean} 仅为注入“发放失败”。只保证数据库事务内原子，不涉及 Redis 会话与外部支付系统。
 */
@AutoConfigureMockMvc
class PaymentGrantIdempotencyTest extends AbstractIntegrationTest {

    private static final String USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";
    private static final String SA_TOKEN_NAME = "dawnward";
    private static final String AMOUNT = "29.90";

    private static final Instant FIXED_INSTANT = Instant.now().plus(365, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
    private static final LocalDateTime FIXED_NOW = LocalDateTime.ofInstant(FIXED_INSTANT, ZoneOffset.UTC);

    @TestConfiguration
    static class FixedClockConfig {
        @Bean
        @Primary
        Clock fixedClock() {
            return Clock.fixed(FIXED_INSTANT, ZoneOffset.UTC);
        }
    }

    @MockitoBean
    AlipaySignatureVerifier signatureVerifier;
    @MockitoBean
    AlipayClient alipayClient;
    @SpyBean
    UserApi userApi;

    @Value("${coco8talk.alipay.app-id}")
    String appId;

    @Autowired
    MockMvc mockMvc;
    @Autowired
    ObjectMapper objectMapper;
    @Autowired
    UserMapper userMapper;
    @Autowired
    MembershipPriceMapper priceMapper;
    @Autowired
    MembershipOrderMapper orderMapper;

    @Test
    void asyncNotifyAndSyncReturnRacing_grantOnlyOnce() throws Exception {
        TestUser user = registerAndLogin();
        String outTradeNo = createOrder(user, "MONTH", 1);
        CyclicBarrier barrier = new CyclicBarrier(2);
        when(signatureVerifier.verify(anyMap())).thenAnswer(inv -> {
            barrier.await(10, TimeUnit.SECONDS);
            return true;
        });
        when(alipayClient.execute(any(AlipayTradeQueryRequest.class))).thenAnswer(inv -> {
            barrier.await(10, TimeUnit.SECONDS);
            return queryResponse("TRADE_SUCCESS", AMOUNT);
        });

        List<MvcResult> results = runConcurrently(
            () -> mockMvc.perform(notify(outTradeNo, AMOUNT, "TRADE_SUCCESS")).andReturn(),
            () -> mockMvc.perform(get("/alipay/return").param("out_trade_no", outTradeNo)).andReturn());

        results.forEach(r -> assertThat(r.getResponse().getStatus()).isEqualTo(200));
        assertThat(results.get(0).getResponse().getContentAsString()).isEqualTo("success");
        assertThat(results.get(1).getResponse().getContentAsString()).contains("支付成功");
        assertPaid(outTradeNo);
        assertThat(expire(user)).isEqualTo(FIXED_NOW.plusMonths(1));
        assertThat(role(user)).isEqualTo(UserRoleEnums.NORMAL.getCode());
    }

    @Test
    void duplicateNotify_returnsSuccessWithoutExtendingAgain() throws Exception {
        TestUser user = registerAndLogin();
        String outTradeNo = createOrder(user, "MONTH", 1);
        when(signatureVerifier.verify(anyMap())).thenReturn(true);

        assertNotify(outTradeNo, AMOUNT, "TRADE_SUCCESS", "success");
        LocalDateTime afterFirst = expire(user);
        assertThat(afterFirst).isEqualTo(FIXED_NOW.plusMonths(1));
        assertNotify(outTradeNo, AMOUNT, "TRADE_SUCCESS", "success");

        assertThat(expire(user)).isEqualTo(afterFirst);
        assertPaid(outTradeNo);
    }

    @Test
    void twoOrdersPaidConcurrently_bothDurationsAccumulate() throws Exception {
        TestUser user = registerAndLogin();
        String first = createOrder(user, "MONTH", 1);
        String second = createOrder(user, "MONTH", 3);
        CyclicBarrier barrier = new CyclicBarrier(2);
        when(signatureVerifier.verify(anyMap())).thenAnswer(inv -> {
            barrier.await(10, TimeUnit.SECONDS);
            return true;
        });

        List<MvcResult> results = runConcurrently(
            () -> mockMvc.perform(notify(first, AMOUNT, "TRADE_SUCCESS")).andReturn(),
            () -> mockMvc.perform(notify(second, AMOUNT, "TRADE_SUCCESS")).andReturn());

        for (MvcResult r : results) {
            assertThat(r.getResponse().getStatus()).isEqualTo(200);
            assertThat(r.getResponse().getContentAsString()).isEqualTo("success");
        }
        assertPaid(first);
        assertPaid(second);
        // 月份相加顺序不同时月末截断可能不同，两种串行顺序的结果都合法；丢失更新只会得到 +1 或 +3 个月。
        assertThat(expire(user)).isIn(
            FIXED_NOW.plusMonths(1).plusMonths(3), FIXED_NOW.plusMonths(3).plusMonths(1));
        assertThat(role(user)).isEqualTo(UserRoleEnums.NORMAL.getCode());
    }

    @Test
    void invalidNotify_doesNotGrantAndOrderStaysPending() throws Exception {
        TestUser user = registerAndLogin();
        String outTradeNo = createOrder(user, "MONTH", 1);

        when(signatureVerifier.verify(anyMap())).thenReturn(false);
        assertNotify(outTradeNo, AMOUNT, "TRADE_SUCCESS", "failure");

        when(signatureVerifier.verify(anyMap())).thenReturn(true);
        assertNotify(outTradeNo, "1.00", "TRADE_SUCCESS", "failure");
        assertNotify(outTradeNo, "abc", "TRADE_SUCCESS", "failure");
        assertNotify(outTradeNo, AMOUNT, "WAIT_BUYER_PAY", "success");

        assertPending(outTradeNo);
        assertThat(expire(user)).isNull();
    }

    @Test
    void wrongAppId_returnsFailureAndDoesNotGrant() throws Exception {
        TestUser user = registerAndLogin();
        String outTradeNo = createOrder(user, "MONTH", 1);
        when(signatureVerifier.verify(anyMap())).thenReturn(true);

        MvcResult result = mockMvc.perform(notify("wrong-app", outTradeNo, AMOUNT, "TRADE_SUCCESS"))
            .andExpect(status().isOk()).andReturn();

        assertThat(result.getResponse().getContentAsString()).isEqualTo("failure");
        assertPending(outTradeNo);
        assertThat(expire(user)).isNull();
    }

    @Test
    void grantFailure_rollsBackOrderStatus_andRetryGrantsExactlyOnce() throws Exception {
        TestUser user = registerAndLogin();
        String outTradeNo = createOrder(user, "MONTH", 1);
        when(signatureVerifier.verify(anyMap())).thenReturn(true);
        doThrow(new IllegalStateException("grant failed")).doCallRealMethod()
            .when(userApi).extendMembership(any(), any(Period.class));

        try {
            assertNotify(outTradeNo, AMOUNT, "TRADE_SUCCESS", "failure");
            assertPending(outTradeNo);
            assertThat(expire(user)).isNull();

            assertNotify(outTradeNo, AMOUNT, "TRADE_SUCCESS", "success");
            assertPaid(outTradeNo);
            assertThat(expire(user)).isEqualTo(FIXED_NOW.plusMonths(1));

            assertNotify(outTradeNo, AMOUNT, "TRADE_SUCCESS", "success");
            assertThat(expire(user)).isEqualTo(FIXED_NOW.plusMonths(1));
        } finally {
            reset(userApi);
        }
    }

    @Test
    void syncReturn_whenAlreadyPaid_returnsSuccessWithoutQueryingAlipay() throws Exception {
        TestUser user = registerAndLogin();
        String outTradeNo = createOrder(user, "MONTH", 1);
        when(signatureVerifier.verify(anyMap())).thenReturn(true);
        assertNotify(outTradeNo, AMOUNT, "TRADE_SUCCESS", "success");
        LocalDateTime afterGrant = expire(user);
        assertThat(afterGrant).isEqualTo(FIXED_NOW.plusMonths(1));

        reset(alipayClient);
        when(alipayClient.execute(any(AlipayTradeQueryRequest.class)))
            .thenThrow(new AlipayApiException("query timeout"));
        assertReturn(outTradeNo, "支付成功");

        verify(alipayClient, never()).execute(any(AlipayTradeQueryRequest.class));
        assertPaid(outTradeNo);
        assertThat(expire(user)).isEqualTo(afterGrant);
    }

    @Test
    void syncReturn_statusOrAmountMismatch_doesNotGrant() throws Exception {
        TestUser user = registerAndLogin();
        String outTradeNo = createOrder(user, "MONTH", 1);

        when(alipayClient.execute(any(AlipayTradeQueryRequest.class)))
            .thenReturn(queryResponse("WAIT_BUYER_PAY", AMOUNT));
        assertReturn(outTradeNo, "订单未支付或支付处理中");

        when(alipayClient.execute(any(AlipayTradeQueryRequest.class)))
            .thenReturn(queryResponse("TRADE_SUCCESS", "1.00"));
        assertReturn(outTradeNo, "金额校验失败");

        AlipayTradeQueryResponse failed = new AlipayTradeQueryResponse();
        failed.setCode("40004");
        failed.setSubCode("ACQ.TRADE_NOT_EXIST");
        failed.setMsg("Business Failed");
        when(alipayClient.execute(any(AlipayTradeQueryRequest.class))).thenReturn(failed);
        assertReturn(outTradeNo, "支付状态查询失败");

        assertPending(outTradeNo);
        assertThat(expire(user)).isNull();
    }

    // ========== helpers ==========

    private record TestUser(long id, Cookie cookie) {
    }

    private TestUser registerAndLogin() throws Exception {
        String account = "acc_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        String credentials = """
            {"userAccount":"%s","userPassword":"Passw0rd!","checkPassword":"Passw0rd!"}
            """.formatted(account);
        MvcResult registered = mockMvc.perform(post("/user/register")
                .header(HttpHeaders.USER_AGENT, USER_AGENT)
                .contentType(MediaType.APPLICATION_JSON).content(credentials))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200))
            .andReturn();
        long id = objectMapper.readTree(registered.getResponse().getContentAsString()).path("data").asLong();

        MvcResult loggedIn = mockMvc.perform(post("/user/login")
                .header(HttpHeaders.USER_AGENT, USER_AGENT)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"userAccount":"%s","userPassword":"Passw0rd!"}
                    """.formatted(account)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200))
            .andReturn();
        Cookie cookie = loggedIn.getResponse().getCookie(SA_TOKEN_NAME);
        assertThat(cookie).isNotNull();
        assertThat(expire(new TestUser(id, cookie))).isNull();
        return new TestUser(id, cookie);
    }

    /** 以唯一币种插入价格并通过 HTTP 下单，返回商户订单号。 */
    private String createOrder(TestUser user, String durationType, int durationValue) throws Exception {
        String currency = "T" + UUID.randomUUID().toString().replace("-", "").substring(0, 6).toUpperCase();
        MembershipPrice price = new MembershipPrice();
        price.setLevelId(1);
        price.setDurationType(durationType);
        price.setDurationValue(durationValue);
        price.setCurrency(currency);
        price.setAmount(new BigDecimal(AMOUNT));
        price.setStatus(1);
        assertThat(priceMapper.insert(price)).isEqualTo(1);

        MvcResult submitted = mockMvc.perform(post("/alipay/submit")
                .cookie(user.cookie)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"levelId":1,"durationType":"%s","durationValue":%d,"currency":"%s"}
                    """.formatted(durationType, durationValue, currency)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200))
            .andReturn();
        String outTradeNo = objectMapper.readTree(submitted.getResponse().getContentAsString())
            .path("data").path("outTradeNo").asText();
        assertPending(outTradeNo);
        return outTradeNo;
    }

    private MockHttpServletRequestBuilder notify(String outTradeNo, String amount, String tradeStatus) {
        return notify(appId, outTradeNo, amount, tradeStatus);
    }

    private MockHttpServletRequestBuilder notify(String notifyAppId, String outTradeNo, String amount,
                                                 String tradeStatus) {
        return post("/alipay/callback")
            .param("app_id", notifyAppId)
            .param("out_trade_no", outTradeNo)
            .param("trade_no", "trade-" + outTradeNo)
            .param("trade_status", tradeStatus)
            .param("total_amount", amount);
    }

    private void assertNotify(String outTradeNo, String amount, String tradeStatus, String expectedBody)
        throws Exception {
        MvcResult result = mockMvc.perform(notify(outTradeNo, amount, tradeStatus))
            .andExpect(status().isOk()).andReturn();
        assertThat(result.getResponse().getContentAsString()).isEqualTo(expectedBody);
    }

    private void assertReturn(String outTradeNo, String expectedFragment) throws Exception {
        MvcResult result = mockMvc.perform(get("/alipay/return").param("out_trade_no", outTradeNo))
            .andExpect(status().isOk()).andReturn();
        assertThat(result.getResponse().getContentAsString()).contains(expectedFragment);
    }

    private AlipayTradeQueryResponse queryResponse(String tradeStatus, String amount) {
        AlipayTradeQueryResponse response = new AlipayTradeQueryResponse();
        response.setCode("10000");
        response.setTradeStatus(tradeStatus);
        response.setTotalAmount(amount);
        response.setTradeNo("trade-sync-" + UUID.randomUUID());
        return response;
    }

    /** 同时启动所有调用，按顺序返回结果；任一调用抛异常则测试失败。 */
    @SafeVarargs
    private static List<MvcResult> runConcurrently(Callable<MvcResult>... calls) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(calls.length);
        try {
            List<Future<MvcResult>> futures = new ArrayList<>();
            for (Callable<MvcResult> call : calls) {
                futures.add(pool.submit(call));
            }
            List<MvcResult> results = new ArrayList<>();
            for (Future<MvcResult> future : futures) {
                results.add(future.get(30, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    private MembershipOrder order(String outTradeNo) {
        return orderMapper.selectByOutTradeNo(outTradeNo);
    }

    private void assertPaid(String outTradeNo) {
        assertThat(order(outTradeNo).getPaymentStatus()).isEqualTo("PAID");
    }

    private void assertPending(String outTradeNo) {
        assertThat(order(outTradeNo).getPaymentStatus()).isEqualTo("PENDING");
    }

    private LocalDateTime expire(TestUser user) {
        return userMapper.selectById(user.id).getVipExpireTime();
    }

    private Integer role(TestUser user) {
        User stored = userMapper.selectById(user.id);
        return stored.getUserRole();
    }
}
