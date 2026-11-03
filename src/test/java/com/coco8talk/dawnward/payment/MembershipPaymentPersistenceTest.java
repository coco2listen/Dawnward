package com.coco8talk.dawnward.payment;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.coco8talk.dawnward.AbstractIntegrationTest;
import com.coco8talk.dawnward.payment.internal.persistence.MembershipOrder;
import com.coco8talk.dawnward.payment.internal.persistence.MembershipOrderMapper;
import com.coco8talk.dawnward.payment.internal.persistence.MembershipPrice;
import com.coco8talk.dawnward.payment.internal.persistence.MembershipPriceMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 会员定价与会员订单真正读写测试库：通过 HTTP 下单，并用 mapper 断言数据库最终状态。
 *
 * <p>MySQL 容器在整个 JVM 内共享且不清库，所以每个用例使用唯一账号和唯一币种（价格唯一键的一部分），
 * 不依赖其他测试的数据。当前 {@code GlobalExceptionHandler} 对业务错误返回 HTTP 200，
 * 错误路径按此约定断言（ADR 0001 合并前）。
 */
@AutoConfigureMockMvc
class MembershipPaymentPersistenceTest extends AbstractIntegrationTest {

    private static final String USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";
    private static final String SA_TOKEN_NAME = "dawnward";

    @Autowired
    MockMvc mockMvc;
    @Autowired
    ObjectMapper objectMapper;
    @Autowired
    MembershipPriceMapper priceMapper;
    @Autowired
    MembershipOrderMapper orderMapper;

    @Test
    void membershipPrice_canBeInsertedAndQueried() {
        String currency = uniqueCurrency();
        MembershipPrice price = insertPrice(currency, new BigDecimal("29.90"));

        MembershipPrice stored = priceMapper.selectById(price.getId());
        assertThat(stored.getLevelId()).isEqualTo(1);
        assertThat(stored.getDurationType()).isEqualTo("MONTH");
        assertThat(stored.getDurationValue()).isEqualTo(1);
        assertThat(stored.getCurrency()).isEqualTo(currency);
        assertThat(stored.getAmount()).isEqualByComparingTo("29.90");
        assertThat(stored.getStatus()).isEqualTo(1);
        assertThat(priceMapper.selectPriceByParam((byte) 1, currency, "MONTH", 1))
            .isEqualByComparingTo("29.90");
    }

    @Test
    void submitOrder_createsPendingMembershipOrder() throws Exception {
        String currency = uniqueCurrency();
        insertPrice(currency, new BigDecimal("29.90"));
        String account = uniqueAccount();
        long userId = register(account);
        Cookie cookie = login(account);

        MvcResult result = mockMvc.perform(post("/alipay/submit")
                .cookie(cookie)
                .contentType(MediaType.APPLICATION_JSON)
                .content(orderRequest(currency)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200))
            .andExpect(jsonPath("$.data.outTradeNo").isNotEmpty())
            .andExpect(jsonPath("$.data.status").value("PENDING"))
            .andExpect(jsonPath("$.data.amount").value(29.90))
            .andExpect(jsonPath("$.data.currency").value(currency))
            .andExpect(jsonPath("$.data.paymentMethod").value("ALIPAY"))
            .andReturn();

        String outTradeNo = objectMapper.readTree(result.getResponse().getContentAsString())
            .path("data").path("outTradeNo").asText();

        List<MembershipOrder> orders = orderMapper.selectList(
            new LambdaQueryWrapper<MembershipOrder>().eq(MembershipOrder::getUserId, userId));
        assertThat(orders).hasSize(1);
        MembershipOrder order = orders.get(0);
        assertThat(order.getOutOrderNo()).isEqualTo(outTradeNo);
        assertThat(order.getAmount()).isEqualByComparingTo("29.90");
        assertThat(order.getCurrency()).isEqualTo(currency);
        assertThat(order.getLevelId()).isEqualTo(1);
        assertThat(order.getDurationType()).isEqualTo("MONTH");
        assertThat(order.getDurationValue()).isEqualTo(1);
        assertThat(order.getPaymentStatus()).isEqualTo("PENDING");
        assertThat(order.getPaymentMethod()).isEqualTo("ALIPAY");
        assertThat(order.getOrderNo()).isNull();
        assertThat(order.getStartTime()).isNotNull();
        assertThat(order.getEndTime()).isAfter(order.getStartTime());
        assertThat(orderMapper.selectByOutTradeNo(outTradeNo).getId()).isEqualTo(order.getId());
    }

    @Test
    void submitOrder_withUnknownPrice_returnsBusinessErrorAndCreatesNoOrder() throws Exception {
        String account = uniqueAccount();
        long userId = register(account);
        Cookie cookie = login(account);

        // HTTP 状态码与 ApiResponse.code 一致（ADR 0001）。
        mockMvc.perform(post("/alipay/submit")
                .cookie(cookie)
                .contentType(MediaType.APPLICATION_JSON)
                .content(orderRequest(uniqueCurrency())))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value(400))
            .andExpect(jsonPath("$.message").value("未找到对应的会员价格信息"));

        assertThat(orderMapper.selectCount(
            new LambdaQueryWrapper<MembershipOrder>().eq(MembershipOrder::getUserId, userId)))
            .isZero();
    }

    private MembershipPrice insertPrice(String currency, BigDecimal amount) {
        MembershipPrice price = new MembershipPrice();
        price.setLevelId(1);
        price.setDurationType("MONTH");
        price.setDurationValue(1);
        price.setCurrency(currency);
        price.setAmount(amount);
        price.setStatus(1);
        assertThat(priceMapper.insert(price)).isEqualTo(1);
        return price;
    }

    private static String orderRequest(String currency) {
        return """
            {"levelId":1,"durationType":"MONTH","durationValue":1,"currency":"%s"}
            """.formatted(currency);
    }

    /** 币种是价格唯一键的一部分，随机币种保证与其他测试的价格不冲突。 */
    private static String uniqueCurrency() {
        return "T" + UUID.randomUUID().toString().replace("-", "").substring(0, 6).toUpperCase();
    }

    private static String uniqueAccount() {
        return "pay_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    }

    private long register(String account) throws Exception {
        String body = """
            {"userAccount":"%s","userPassword":"Passw0rd!","checkPassword":"Passw0rd!"}
            """.formatted(account);
        MvcResult result = mockMvc.perform(post("/user/register")
                .header(HttpHeaders.USER_AGENT, USER_AGENT)
                .contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200))
            .andReturn();
        JsonNode data = objectMapper.readTree(result.getResponse().getContentAsString()).path("data");
        return data.asLong();
    }

    private Cookie login(String account) throws Exception {
        String body = """
            {"userAccount":"%s","userPassword":"Passw0rd!"}
            """.formatted(account);
        MvcResult result = mockMvc.perform(post("/user/login")
                .header(HttpHeaders.USER_AGENT, USER_AGENT)
                .contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200))
            .andReturn();
        Cookie cookie = result.getResponse().getCookie(SA_TOKEN_NAME);
        assertThat(cookie).as("login must set the Sa-Token session cookie").isNotNull();
        return cookie;
    }
}
