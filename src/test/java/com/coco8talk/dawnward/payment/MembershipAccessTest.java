package com.coco8talk.dawnward.payment;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.coco8talk.dawnward.AbstractIntegrationTest;
import com.coco8talk.dawnward.auth.api.UserRoleEnums;
import com.coco8talk.dawnward.payment.integration.AlipaySignatureVerifier;
import com.coco8talk.dawnward.payment.model.entity.MembershipOrder;
import com.coco8talk.dawnward.payment.mapper.MembershipOrderMapper;
import com.coco8talk.dawnward.payment.model.entity.MembershipPrice;
import com.coco8talk.dawnward.payment.mapper.MembershipPriceMapper;
import com.coco8talk.dawnward.question.model.entity.Question;
import com.coco8talk.dawnward.question.mapper.QuestionMapper;
import com.coco8talk.dawnward.user.model.entity.User;
import com.coco8talk.dawnward.user.mapper.UserMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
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

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 有效会员判断与付费续期（ADR 0003）：全程走 HTTP，并用 mapper 断言数据库最终状态。
 *
 * <p>注入的固定 {@link Clock} 比真实时间晚一年，所以“真实时间下仍有效、固定时钟下已过期”的会员到期时间
 * 只有在判断确实使用 {@code Clock} 时才会被遮罩答案。每个用例使用唯一账号、唯一币种和独立题目（详情会被缓存）。
 */
@AutoConfigureMockMvc
class MembershipAccessTest extends AbstractIntegrationTest {

    private static final String USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";
    private static final String SA_TOKEN_NAME = "dawnward";
    private static final String FULL_ANSWER = "full answer";
    private static final String MASKED_ANSWER = "该题目答案仅VIP用户可见";

    /** 固定“现在”，秒级精度，避免 MySQL DATETIME 的小数秒舍入影响精确断言。 */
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

    @Value("${coco8talk.alipay.app-id}")
    String appId;

    @Autowired
    MockMvc mockMvc;
    @Autowired
    ObjectMapper objectMapper;
    @Autowired
    UserMapper userMapper;
    @Autowired
    QuestionMapper questionMapper;
    @Autowired
    MembershipPriceMapper priceMapper;
    @Autowired
    MembershipOrderMapper orderMapper;

    @Test
    void expiredMember_seesMaskedAnswer_evenIfRealTimeWouldStillBeValid() throws Exception {
        // 到期时间在真实时间之后（真实时钟下有效），但早于固定时钟的现在（已过期）。
        TestUser user = registerAndLogin(FIXED_NOW.minusDays(180));
        Long questionId = seedMemberOnlyQuestion();

        assertThat(Instant.now()).isBefore(FIXED_INSTANT.minus(180, ChronoUnit.DAYS));
        assertAnswer(user.cookie, questionId, MASKED_ANSWER);
    }

    @Test
    void cachedRestrictedAnswerStaysCompleteAfterGuestAndExpiredMemberRead() throws Exception {
        TestUser expired = registerAndLogin(FIXED_NOW.minusDays(180));
        TestUser valid = registerAndLogin(FIXED_NOW.plusDays(10));
        TestUser admin = registerAndLogin(FIXED_NOW.minusDays(180));
        setRole(admin.id, UserRoleEnums.ADMIN);
        Long questionId = seedMemberOnlyQuestion();

        mockMvc.perform(get("/questions/{id}", questionId.toString()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200))
            .andExpect(jsonPath("$.data.answer").value(MASKED_ANSWER));
        assertAnswer(expired.cookie, questionId, MASKED_ANSWER);
        assertAnswer(valid.cookie, questionId, FULL_ANSWER);
        assertAnswer(admin.cookie, questionId, FULL_ANSWER);
    }

    @Test
    void validMember_seesFullAnswer() throws Exception {
        TestUser user = registerAndLogin(FIXED_NOW.plusDays(10));

        assertAnswer(user.cookie, seedMemberOnlyQuestion(), FULL_ANSWER);
    }

    @Test
    void membershipCheckReadsDatabase_notSessionRole() throws Exception {
        TestUser user = registerAndLogin(FIXED_NOW.plusDays(10));
        Long questionId = seedMemberOnlyQuestion();
        assertAnswer(user.cookie, questionId, FULL_ANSWER);

        setRole(user.id, UserRoleEnums.BAN);
        assertAnswer(user.cookie, questionId, MASKED_ANSWER);

        setRole(user.id, UserRoleEnums.ADMIN);
        assertAnswer(user.cookie, questionId, FULL_ANSWER);
    }

    @Test
    void admin_seesFullAnswer_evenWhenMembershipExpired() throws Exception {
        LocalDateTime expired = FIXED_NOW.minusDays(180);
        TestUser admin = registerAndLogin(expired);
        setRole(admin.id, UserRoleEnums.ADMIN);

        assertAnswer(admin.cookie, seedMemberOnlyQuestion(), FULL_ANSWER);
        User stored = userMapper.selectById(admin.id);
        assertThat(stored.getUserRole()).isEqualTo(UserRoleEnums.ADMIN.getCode());
        assertThat(stored.getVipExpireTime()).isEqualTo(expired);
    }

    @Test
    void renewalThroughPaymentCallback_unlocksAnswerWithoutRelogin() throws Exception {
        TestUser user = registerAndLogin(FIXED_NOW.minusDays(180));
        Long questionId = seedMemberOnlyQuestion();
        assertAnswer(user.cookie, questionId, MASKED_ANSWER);

        pay(user);

        assertAnswer(user.cookie, questionId, FULL_ANSWER);
        User stored = userMapper.selectById(user.id);
        assertThat(stored.getUserRole()).isEqualTo(UserRoleEnums.NORMAL.getCode());
        assertThat(stored.getVipExpireTime()).isEqualTo(FIXED_NOW.plusMonths(1));
    }

    @Test
    void adminPayment_stacksOntoExistingExpiryAndKeepsRole() throws Exception {
        LocalDateTime existing = FIXED_NOW.plusDays(20);
        TestUser admin = registerAndLogin(existing);
        setRole(admin.id, UserRoleEnums.ADMIN);

        pay(admin);

        User stored = userMapper.selectById(admin.id);
        assertThat(stored.getUserRole()).isEqualTo(UserRoleEnums.ADMIN.getCode());
        assertThat(stored.getVipExpireTime()).isEqualTo(existing.plusMonths(1));
        assertAnswer(admin.cookie, seedMemberOnlyQuestion(), FULL_ANSWER);
    }

    @Test
    void bannedUser_paymentKeepsRoleAndExtendsExpiry_butStillSeesMaskedAnswer() throws Exception {
        LocalDateTime existing = FIXED_NOW.plusDays(20);
        TestUser banned = registerAndLogin(existing);
        setRole(banned.id, UserRoleEnums.BAN);
        Long questionId = seedMemberOnlyQuestion();
        assertAnswer(banned.cookie, questionId, MASKED_ANSWER);

        pay(banned);

        User stored = userMapper.selectById(banned.id);
        assertThat(stored.getUserRole()).isEqualTo(UserRoleEnums.BAN.getCode());
        assertThat(stored.getVipExpireTime()).isEqualTo(existing.plusMonths(1));
        assertAnswer(banned.cookie, questionId, MASKED_ANSWER);
    }

    // ========== helpers ==========

    private record TestUser(long id, Cookie cookie) {
    }

    /** 注册并登录一个普通用户，再把会员到期时间直接写入数据库。 */
    private TestUser registerAndLogin(LocalDateTime vipExpireTime) throws Exception {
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

        User update = new User();
        update.setId(id);
        update.setVipExpireTime(vipExpireTime);
        userMapper.updateById(update);
        assertThat(userMapper.selectById(id).getUserRole()).isEqualTo(UserRoleEnums.NORMAL.getCode());
        return new TestUser(id, cookie);
    }

    private void setRole(long userId, UserRoleEnums role) {
        User update = new User();
        update.setId(userId);
        update.setUserRole(role.getCode());
        userMapper.updateById(update);
    }

    private Long seedMemberOnlyQuestion() {
        Question question = new Question();
        question.setTitle("member-only-" + UUID.randomUUID());
        question.setContent("content");
        question.setAnswer(FULL_ANSWER);
        question.setCreateUserId(1L);
        question.setTags(List.of("membership"));
        question.setDifficulty(1);
        question.setViewNum(0);
        question.setThumbNum(0);
        question.setFavourNum(0);
        question.setNeedVip(1);
        question.setReviewStatus(1);
        questionMapper.insert(question);
        return question.getId();
    }

    private void assertAnswer(Cookie cookie, Long questionId, String expectedAnswer) throws Exception {
        mockMvc.perform(get("/questions/{id}", questionId.toString()).cookie(cookie))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200))
            .andExpect(jsonPath("$.data.answer").value(expectedAnswer));
    }

    /** 下一个一个月会员订单并触发支付宝异步回调（验签由测试桩放行）。 */
    private void pay(TestUser user) throws Exception {
        when(signatureVerifier.verify(anyMap())).thenReturn(true);
        String currency = "T" + UUID.randomUUID().toString().replace("-", "").substring(0, 6).toUpperCase();
        MembershipPrice price = new MembershipPrice();
        price.setLevelId(1);
        price.setDurationType("MONTH");
        price.setDurationValue(1);
        price.setCurrency(currency);
        price.setAmount(new BigDecimal("29.90"));
        price.setStatus(1);
        assertThat(priceMapper.insert(price)).isEqualTo(1);

        MvcResult submitted = mockMvc.perform(post("/alipay/submit")
                .cookie(user.cookie)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"levelId":1,"durationType":"MONTH","durationValue":1,"currency":"%s"}
                    """.formatted(currency)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200))
            .andReturn();
        String outTradeNo = objectMapper.readTree(submitted.getResponse().getContentAsString())
            .path("data").path("outTradeNo").asText();

        MvcResult callback = mockMvc.perform(post("/alipay/callback")
                .param("app_id", appId)
                .param("out_trade_no", outTradeNo)
                .param("trade_no", "trade-" + outTradeNo)
                .param("trade_status", "TRADE_SUCCESS")
                .param("total_amount", "29.90"))
            .andExpect(status().isOk())
            .andReturn();
        assertThat(callback.getResponse().getContentAsString()).isEqualTo("success");

        List<MembershipOrder> orders = orderMapper.selectList(
            new LambdaQueryWrapper<MembershipOrder>().eq(MembershipOrder::getUserId, user.id));
        assertThat(orders).hasSize(1);
        assertThat(orders.get(0).getPaymentStatus()).isEqualTo("PAID");
    }
}
