package com.coco8talk.dawnward.payment;

import com.alipay.api.AlipayClient;
import com.alipay.api.request.AlipayTradePagePayRequest;
import com.alipay.api.response.AlipayTradePagePayResponse;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.coco8talk.dawnward.AbstractIntegrationTest;
import com.coco8talk.dawnward.payment.internal.AlipaySignatureVerifier;
import com.coco8talk.dawnward.payment.internal.persistence.MembershipOrder;
import com.coco8talk.dawnward.payment.internal.persistence.MembershipOrderMapper;
import com.coco8talk.dawnward.payment.internal.persistence.MembershipPrice;
import com.coco8talk.dawnward.payment.internal.persistence.MembershipPriceMapper;
import com.coco8talk.dawnward.user.internal.persistence.UserMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 我的订单查询、交易关闭、待支付失效展示与试用时长拒绝：走 HTTP，并用 mapper 断言数据库最终状态。
 *
 * <p>固定 {@link Clock} 比真实时间晚一年，用来证明订单创建时间与失效判定都取自注入的 {@code Clock}。
 */
@AutoConfigureMockMvc
class MembershipOrderListTest extends AbstractIntegrationTest {

    private static final String USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";
    private static final String SA_TOKEN_NAME = "dawnward";
    private static final String AMOUNT = "19.90";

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

    // ========== 查询 ==========

    @Test
    void listOrders_onlyReturnsCurrentUsersOrders() throws Exception {
        TestUser alice = registerAndLogin();
        TestUser bob = registerAndLogin();
        MembershipOrder a1 = insertOrder(alice, "PENDING", FIXED_NOW.minusMinutes(1));
        MembershipOrder a2 = insertOrder(alice, "PAID", FIXED_NOW.minusMinutes(2));
        MembershipOrder b1 = insertOrder(bob, "PAID", FIXED_NOW.minusMinutes(3));

        JsonNode aliceData = list(alice, "1", "10");
        JsonNode bobData = list(bob, "1", "10");

        assertThat(ids(aliceData)).containsExactly(a1.getId().toString(), a2.getId().toString());
        assertThat(aliceData.path("total").asLong()).isEqualTo(2);
        assertThat(ids(bobData)).containsExactly(b1.getId().toString());
        assertThat(bobData.path("total").asLong()).isEqualTo(1);
        assertThat(orderMapper.selectCount(userOrders(alice))).isEqualTo(2);
        assertThat(orderMapper.selectCount(userOrders(bob))).isEqualTo(1);
    }

    @Test
    void listOrders_returnsDisplayFields() throws Exception {
        TestUser user = registerAndLogin();
        MembershipOrder order = insertOrder(user, "PAID", FIXED_NOW.minusDays(1));

        JsonNode item = list(user, "1", "10").path("records").get(0);

        assertThat(item.path("id").asText()).isEqualTo(order.getId().toString());
        assertThat(item.path("outTradeNo").asText()).isEqualTo(order.getOutOrderNo());
        assertThat(item.path("status").asText()).isEqualTo("PAID");
        assertThat(new BigDecimal(item.path("amount").asText())).isEqualByComparingTo(AMOUNT);
        assertThat(item.path("currency").asText()).isEqualTo(order.getCurrency());
        assertThat(item.path("durationType").asText()).isEqualTo("MONTH");
        assertThat(item.path("durationValue").asInt()).isEqualTo(1);
        assertThat(LocalDateTime.parse(item.path("createTime").asText())).isEqualTo(FIXED_NOW.minusDays(1));
    }

    @Test
    void listOrders_paginatesWithStableOrder_newestFirstThenIdDesc() throws Exception {
        TestUser user = registerAndLogin();
        LocalDateTime tie = FIXED_NOW.minusHours(1);
        MembershipOrder oldest = insertOrder(user, "PAID", FIXED_NOW.minusDays(2));
        MembershipOrder tieFirst = insertOrder(user, "PAID", tie);
        MembershipOrder tieSecond = insertOrder(user, "PAID", tie);
        MembershipOrder newest = insertOrder(user, "PAID", FIXED_NOW.minusMinutes(1));
        MembershipOrder middle = insertOrder(user, "PAID", FIXED_NOW.minusHours(30));
        assertThat(tieSecond.getId()).isGreaterThan(tieFirst.getId());

        List<String> expected = List.of(newest, tieSecond, tieFirst, middle, oldest).stream()
            .map(o -> o.getId().toString()).toList();

        JsonNode page1 = list(user, "1", "2");
        JsonNode page2 = list(user, "2", "2");
        JsonNode page3 = list(user, "3", "2");
        JsonNode page4 = list(user, "4", "2");

        List<String> collected = new ArrayList<>();
        collected.addAll(ids(page1));
        collected.addAll(ids(page2));
        collected.addAll(ids(page3));
        assertThat(collected).containsExactlyElementsOf(expected);
        assertThat(ids(page1)).hasSize(2);
        assertThat(ids(page3)).hasSize(1);
        assertThat(page1.path("total").asLong()).isEqualTo(5);
        assertThat(page2.path("current").asLong()).isEqualTo(2);
        assertThat(page2.path("size").asLong()).isEqualTo(2);
        assertThat(ids(page4)).isEmpty();
        assertThat(page4.path("total").asLong()).isEqualTo(5);
    }

    @Test
    void listOrders_defaultsToFirstPageOfTen() throws Exception {
        TestUser user = registerAndLogin();
        for (int i = 0; i < 11; i++) {
            insertOrder(user, "PAID", FIXED_NOW.minusMinutes(i + 1));
        }

        MvcResult result = mockMvc.perform(get("/membership/orders").cookie(user.cookie))
            .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200)).andReturn();
        JsonNode data = objectMapper.readTree(result.getResponse().getContentAsString()).path("data");

        assertThat(ids(data)).hasSize(10);
        assertThat(data.path("total").asLong()).isEqualTo(11);
        assertThat(orderMapper.selectCount(userOrders(user))).isEqualTo(11);
    }

    @Test
    void listOrders_maxPageSizeTwentyAccepted_zeroAndOverLimitAndBadFormatRejected() throws Exception {
        TestUser user = registerAndLogin();
        insertOrder(user, "PAID", FIXED_NOW.minusMinutes(1));

        assertThat(list(user, "1", "20").path("size").asLong()).isEqualTo(20);
        assertBadRequest(user, "1", "21");
        assertBadRequest(user, "1", "0");
        assertBadRequest(user, "1", "-1");
        assertBadRequest(user, "0", "10");
        assertBadRequest(user, "-1", "10");
        assertBadRequest(user, "abc", "10");
        assertBadRequest(user, "1", "abc");
        assertThat(orderMapper.selectCount(userOrders(user))).isEqualTo(1);
    }

    @Test
    void listOrders_withoutLogin_returns401() throws Exception {
        mockMvc.perform(get("/membership/orders"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value(401));
    }

    // ========== 待支付失效展示 ==========

    @Test
    void listOrders_pendingBeyondPaymentTimeout_showsExpired_databaseStaysPending() throws Exception {
        TestUser user = registerAndLogin();
        MembershipOrder expired = insertOrder(user, "PENDING", FIXED_NOW.minusMinutes(31));
        MembershipOrder atDeadline = insertOrder(user, "PENDING", FIXED_NOW.minusMinutes(30));
        MembershipOrder fresh = insertOrder(user, "PENDING", FIXED_NOW.minusMinutes(29));
        MembershipOrder oldPaid = insertOrder(user, "PAID", FIXED_NOW.minusDays(3));
        MembershipOrder oldFailed = insertOrder(user, "FAILED", FIXED_NOW.minusDays(4));

        JsonNode data = list(user, "1", "10");

        assertThat(statusOf(data, expired)).isEqualTo("EXPIRED");
        assertThat(statusOf(data, atDeadline)).isEqualTo("PENDING");
        assertThat(statusOf(data, fresh)).isEqualTo("PENDING");
        assertThat(statusOf(data, oldPaid)).isEqualTo("PAID");
        assertThat(statusOf(data, oldFailed)).isEqualTo("FAILED");
        assertThat(orderMapper.selectById(expired.getId()).getPaymentStatus()).isEqualTo("PENDING");
        assertThat(orderMapper.selectById(atDeadline.getId()).getPaymentStatus()).isEqualTo("PENDING");
        assertThat(orderMapper.selectById(fresh.getId()).getPaymentStatus()).isEqualTo("PENDING");
    }

    @Test
    void submitThenList_orderCreatedWithInjectedClock_showsPending() throws Exception {
        TestUser user = registerAndLogin();
        String outTradeNo = submit(user, "MONTH", 1, insertPrice("MONTH", 1)).outTradeNo;

        MembershipOrder stored = orderMapper.selectByOutTradeNo(outTradeNo);
        assertThat(stored.getCreatedAt()).isEqualTo(FIXED_NOW);
        assertThat(stored.getStartTime()).isEqualTo(FIXED_NOW);
        assertThat(stored.getEndTime()).isEqualTo(FIXED_NOW.plusMonths(1));
        JsonNode item = list(user, "1", "10").path("records").get(0);
        assertThat(item.path("outTradeNo").asText()).isEqualTo(outTradeNo);
        assertThat(item.path("status").asText()).isEqualTo("PENDING");
        assertThat(LocalDateTime.parse(item.path("createTime").asText())).isEqualTo(FIXED_NOW);
    }

    // ========== 交易关闭 ==========

    @Test
    void tradeClosedNotify_marksPendingOrderFailed_noGrant_idempotent() throws Exception {
        when(signatureVerifier.verify(anyMap())).thenReturn(true);
        TestUser user = registerAndLogin();
        String outTradeNo = submit(user, "MONTH", 1, insertPrice("MONTH", 1)).outTradeNo;

        assertNotify(outTradeNo, "TRADE_CLOSED", "success");
        assertNotify(outTradeNo, "TRADE_CLOSED", "success");

        assertThat(orderMapper.selectByOutTradeNo(outTradeNo).getPaymentStatus()).isEqualTo("FAILED");
        assertThat(userMapper.selectById(user.id).getVipExpireTime()).isNull();
        assertThat(list(user, "1", "10").path("records").get(0).path("status").asText()).isEqualTo("FAILED");
    }

    @Test
    void tradeClosedNotify_afterPaid_doesNotOverridePaidOrRevokeMembership() throws Exception {
        when(signatureVerifier.verify(anyMap())).thenReturn(true);
        TestUser user = registerAndLogin();
        String outTradeNo = submit(user, "MONTH", 1, insertPrice("MONTH", 1)).outTradeNo;
        assertNotify(outTradeNo, "TRADE_SUCCESS", "success");
        LocalDateTime expireAfterPay = userMapper.selectById(user.id).getVipExpireTime();
        assertThat(expireAfterPay).isEqualTo(FIXED_NOW.plusMonths(1));

        assertNotify(outTradeNo, "TRADE_CLOSED", "success");

        assertThat(orderMapper.selectByOutTradeNo(outTradeNo).getPaymentStatus()).isEqualTo("PAID");
        assertThat(userMapper.selectById(user.id).getVipExpireTime()).isEqualTo(expireAfterPay);
    }

    @Test
    void tradeClosedNotify_afterFailed_laterSuccessNotifyDoesNotGrant() throws Exception {
        when(signatureVerifier.verify(anyMap())).thenReturn(true);
        TestUser user = registerAndLogin();
        String outTradeNo = submit(user, "MONTH", 1, insertPrice("MONTH", 1)).outTradeNo;
        assertNotify(outTradeNo, "TRADE_CLOSED", "success");

        assertNotify(outTradeNo, "TRADE_SUCCESS", "success");

        assertThat(orderMapper.selectByOutTradeNo(outTradeNo).getPaymentStatus()).isEqualTo("FAILED");
        assertThat(userMapper.selectById(user.id).getVipExpireTime()).isNull();
    }

    @Test
    void tradeClosedNotify_unknownOrder_returnsSuccessWithoutSideEffects() throws Exception {
        when(signatureVerifier.verify(anyMap())).thenReturn(true);
        String unknown = "no-such-" + UUID.randomUUID();

        assertNotify(unknown, "TRADE_CLOSED", "success");

        assertThat(orderMapper.selectByOutTradeNo(unknown)).isNull();
    }

    @Test
    void tradeClosedNotify_invalidSignature_leavesOrderPending() throws Exception {
        when(signatureVerifier.verify(anyMap())).thenReturn(false);
        TestUser user = registerAndLogin();
        String outTradeNo = submit(user, "MONTH", 1, insertPrice("MONTH", 1)).outTradeNo;

        assertNotify(outTradeNo, "TRADE_CLOSED", "failure");

        assertThat(orderMapper.selectByOutTradeNo(outTradeNo).getPaymentStatus()).isEqualTo("PENDING");
    }

    // ========== 支付页 ==========

    @Test
    void pay_pendingBeyondTimeout_returns400_withoutCallingAlipay() throws Exception {
        TestUser user = registerAndLogin();
        MembershipOrder expired = insertOrder(user, "PENDING", FIXED_NOW.minusMinutes(31));

        assertPayRejected(user, expired);

        verify(alipayClient, never()).pageExecute(any(AlipayTradePagePayRequest.class));
        assertThat(orderMapper.selectById(expired.getId()).getPaymentStatus()).isEqualTo("PENDING");
    }

    @Test
    void pay_paidOrFailedOrder_returns400_withoutCallingAlipay() throws Exception {
        TestUser user = registerAndLogin();
        MembershipOrder paid = insertOrder(user, "PAID", FIXED_NOW.minusMinutes(1));
        MembershipOrder failed = insertOrder(user, "FAILED", FIXED_NOW.minusMinutes(1));

        assertPayRejected(user, paid);
        assertPayRejected(user, failed);

        verify(alipayClient, never()).pageExecute(any(AlipayTradePagePayRequest.class));
        assertThat(orderMapper.selectById(paid.getId()).getPaymentStatus()).isEqualTo("PAID");
        assertThat(orderMapper.selectById(failed.getId()).getPaymentStatus()).isEqualTo("FAILED");
    }

    @Test
    void pay_newPendingOrder_sendsTimeoutExpress30m_databaseStaysPending() throws Exception {
        AlipayTradePagePayResponse response = new AlipayTradePagePayResponse();
        response.setBody("<form>pay</form>");
        when(alipayClient.pageExecute(any(AlipayTradePagePayRequest.class))).thenReturn(response);
        TestUser user = registerAndLogin();
        String outTradeNo = submit(user, "MONTH", 1, insertPrice("MONTH", 1)).outTradeNo;

        mockMvc.perform(get("/alipay/pay/" + outTradeNo).cookie(user.cookie)).andExpect(status().isOk());

        JsonNode biz = capturedBizContent();
        assertThat(biz.path("timeout_express").asText()).isEqualTo("30m");
        assertThat(biz.path("out_trade_no").asText()).isEqualTo(outTradeNo);
        assertThat(new BigDecimal(biz.path("total_amount").asText())).isEqualByComparingTo(AMOUNT);
        assertThat(biz.path("subject").asText()).isNotBlank();
        assertThat(biz.path("product_code").asText()).isEqualTo("FAST_INSTANT_TRADE_PAY");
        assertThat(orderMapper.selectByOutTradeNo(outTradeNo).getPaymentStatus()).isEqualTo("PENDING");
    }

    @Test
    void pay_pendingNearDeadline_roundsRemainingUpToMinutes_minimumOneMinute() throws Exception {
        AlipayTradePagePayResponse response = new AlipayTradePagePayResponse();
        response.setBody("<form>pay</form>");
        when(alipayClient.pageExecute(any(AlipayTradePagePayRequest.class))).thenReturn(response);
        TestUser user = registerAndLogin();
        MembershipOrder remaining10m30s = insertOrder(user, "PENDING", FIXED_NOW.minusMinutes(19).minusSeconds(30));
        MembershipOrder remaining10s = insertOrder(user, "PENDING", FIXED_NOW.minusMinutes(29).minusSeconds(50));

        mockMvc.perform(get("/alipay/pay/" + remaining10m30s.getOutOrderNo()).cookie(user.cookie))
            .andExpect(status().isOk());
        mockMvc.perform(get("/alipay/pay/" + remaining10s.getOutOrderNo()).cookie(user.cookie))
            .andExpect(status().isOk());

        ArgumentCaptor<AlipayTradePagePayRequest> captor = ArgumentCaptor.forClass(AlipayTradePagePayRequest.class);
        verify(alipayClient, org.mockito.Mockito.times(2)).pageExecute(captor.capture());
        assertThat(objectMapper.readTree(captor.getAllValues().get(0).getBizContent()).path("timeout_express").asText())
            .isEqualTo("11m");
        assertThat(objectMapper.readTree(captor.getAllValues().get(1).getBizContent()).path("timeout_express").asText())
            .isEqualTo("1m");
    }

    private void assertPayRejected(TestUser user, MembershipOrder order) throws Exception {
        mockMvc.perform(get("/alipay/pay/" + order.getOutOrderNo()).cookie(user.cookie))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value(400));
    }

    private JsonNode capturedBizContent() throws Exception {
        ArgumentCaptor<AlipayTradePagePayRequest> captor = ArgumentCaptor.forClass(AlipayTradePagePayRequest.class);
        verify(alipayClient).pageExecute(captor.capture());
        return objectMapper.readTree(captor.getValue().getBizContent());
    }

    // ========== 试用时长 ==========

    @Test
    void submit_trialDuration_isRejected_evenWhenTrialPriceExists_noOrderCreated() throws Exception {
        TestUser user = registerAndLogin();
        String currency = insertPrice("TRIAL", 7);
        assertThat(priceMapper.selectPriceByParam((byte) 1, currency, "TRIAL", 7)).isNotNull();

        mockMvc.perform(submitRequest(user, "TRIAL", 7, currency))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value(400));

        assertThat(orderMapper.selectCount(userOrders(user))).isZero();
    }

    @Test
    void submit_unknownDurationType_isRejected_noOrderCreated() throws Exception {
        TestUser user = registerAndLogin();
        String currency = insertPrice("WEEK", 1);

        mockMvc.perform(submitRequest(user, "WEEK", 1, currency))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value(400));

        assertThat(orderMapper.selectCount(userOrders(user))).isZero();
    }

    // ========== helpers ==========

    private record TestUser(long id, Cookie cookie) {
    }

    private record Submitted(String outTradeNo) {
    }

    private JsonNode list(TestUser user, String current, String pageSize) throws Exception {
        MvcResult result = mockMvc.perform(get("/membership/orders")
                .cookie(user.cookie).param("current", current).param("pageSize", pageSize))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200))
            .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).path("data");
    }

    private void assertBadRequest(TestUser user, String current, String pageSize) throws Exception {
        mockMvc.perform(get("/membership/orders")
                .cookie(user.cookie).param("current", current).param("pageSize", pageSize))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value(400));
    }

    private static List<String> ids(JsonNode data) {
        List<String> ids = new ArrayList<>();
        data.path("records").forEach(n -> ids.add(n.path("id").asText()));
        return ids;
    }

    private static String statusOf(JsonNode data, MembershipOrder order) {
        for (JsonNode n : data.path("records")) {
            if (n.path("id").asText().equals(order.getId().toString())) {
                return n.path("status").asText();
            }
        }
        throw new AssertionError("order not in response: " + order.getId());
    }

    private LambdaQueryWrapper<MembershipOrder> userOrders(TestUser user) {
        return new LambdaQueryWrapper<MembershipOrder>().eq(MembershipOrder::getUserId, user.id);
    }

    private TestUser registerAndLogin() throws Exception {
        String account = "acc_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        MvcResult registered = mockMvc.perform(post("/user/register")
                .header(HttpHeaders.USER_AGENT, USER_AGENT)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"userAccount":"%s","userPassword":"Passw0rd!","checkPassword":"Passw0rd!"}
                    """.formatted(account)))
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
        return new TestUser(id, cookie);
    }

    /** 以唯一币种插入启用价格（等级 1），返回币种。 */
    private String insertPrice(String durationType, int durationValue) {
        String currency = "T" + UUID.randomUUID().toString().replace("-", "").substring(0, 6).toUpperCase();
        MembershipPrice price = new MembershipPrice();
        price.setLevelId(1);
        price.setDurationType(durationType);
        price.setDurationValue(durationValue);
        price.setCurrency(currency);
        price.setAmount(new BigDecimal(AMOUNT));
        price.setStatus(1);
        assertThat(priceMapper.insert(price)).isEqualTo(1);
        return currency;
    }

    private MockHttpServletRequestBuilder submitRequest(TestUser user, String durationType, int durationValue,
                                                        String currency) {
        return post("/alipay/submit")
            .cookie(user.cookie)
            .contentType(MediaType.APPLICATION_JSON)
            .content("""
                {"levelId":1,"durationType":"%s","durationValue":%d,"currency":"%s"}
                """.formatted(durationType, durationValue, currency));
    }

    private Submitted submit(TestUser user, String durationType, int durationValue, String currency)
        throws Exception {
        MvcResult submitted = mockMvc.perform(submitRequest(user, durationType, durationValue, currency))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200))
            .andReturn();
        return new Submitted(objectMapper.readTree(submitted.getResponse().getContentAsString())
            .path("data").path("outTradeNo").asText());
    }

    /** 直接写库造订单，用于构造指定状态与创建时间。 */
    private MembershipOrder insertOrder(TestUser user, String paymentStatus, LocalDateTime createdAt) {
        MembershipOrder order = new MembershipOrder();
        order.setUserId(user.id);
        order.setOutOrderNo("t" + UUID.randomUUID().toString().replace("-", ""));
        order.setLevelId(1);
        order.setDurationType("MONTH");
        order.setDurationValue(1);
        order.setAmount(new BigDecimal(AMOUNT));
        order.setCurrency("CNY");
        order.setPaymentStatus(paymentStatus);
        order.setPaymentMethod("ALIPAY");
        order.setStartTime(createdAt);
        order.setEndTime(createdAt.plusMonths(1));
        order.setCreatedAt(createdAt);
        order.setUpdatedAt(createdAt);
        assertThat(orderMapper.insert(order)).isEqualTo(1);
        return order;
    }

    private void assertNotify(String outTradeNo, String tradeStatus, String expectedBody) throws Exception {
        ResultActions actions = mockMvc.perform(post("/alipay/callback")
            .param("app_id", appId)
            .param("out_trade_no", outTradeNo)
            .param("trade_no", "trade-" + outTradeNo)
            .param("trade_status", tradeStatus)
            .param("total_amount", AMOUNT));
        MvcResult result = actions.andExpect(status().isOk()).andReturn();
        assertThat(result.getResponse().getContentAsString()).isEqualTo(expectedBody);
    }
}
