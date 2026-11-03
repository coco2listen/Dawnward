package com.coco8talk.dawnward.payment;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.coco8talk.dawnward.AbstractIntegrationTest;
import com.coco8talk.dawnward.auth.api.UserRoleEnums;
import com.coco8talk.dawnward.payment.internal.persistence.MembershipPrice;
import com.coco8talk.dawnward.payment.internal.persistence.MembershipPriceMapper;
import com.coco8talk.dawnward.user.internal.persistence.User;
import com.coco8talk.dawnward.user.internal.persistence.UserMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 当前用户信息中的会员状态与启用价格列表：走 HTTP，并用 mapper 断言数据库最终状态。
 *
 * <p>固定 {@link Clock} 比真实时间晚一年，用来证明有效会员判断使用的是注入的 {@code Clock}。
 */
@AutoConfigureMockMvc
class MembershipInfoTest extends AbstractIntegrationTest {

    private static final String USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";
    private static final String SA_TOKEN_NAME = "dawnward";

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

    @Autowired
    MockMvc mockMvc;
    @Autowired
    ObjectMapper objectMapper;
    @Autowired
    UserMapper userMapper;
    @Autowired
    MembershipPriceMapper priceMapper;

    @Test
    void currentUser_validMember_returnsExpiryAndValidTrue() throws Exception {
        LocalDateTime expire = FIXED_NOW.plusDays(10);
        TestUser user = registerAndLogin(expire);

        JsonNode data = currentUser(user.cookie);

        assertThat(data.path("validMember").asBoolean()).isTrue();
        assertThat(LocalDateTime.parse(data.path("vipExpireTime").asText())).isEqualTo(expire);
        User stored = userMapper.selectById(user.id);
        assertThat(stored.getVipExpireTime()).isEqualTo(expire);
        assertThat(stored.getUserRole()).isEqualTo(UserRoleEnums.NORMAL.getCode());
    }

    @Test
    void currentUser_expiredMember_returnsExpiryAndValidFalse_evenIfRealTimeWouldStillBeValid() throws Exception {
        LocalDateTime expire = FIXED_NOW.minusDays(180);
        assertThat(Instant.now()).isBefore(FIXED_INSTANT.minus(180, ChronoUnit.DAYS));
        TestUser user = registerAndLogin(expire);

        JsonNode data = currentUser(user.cookie);

        assertThat(data.path("validMember").asBoolean(true)).isFalse();
        assertThat(LocalDateTime.parse(data.path("vipExpireTime").asText())).isEqualTo(expire);
        assertThat(userMapper.selectById(user.id).getVipExpireTime()).isEqualTo(expire);
    }

    @Test
    void currentUser_neverPurchased_omitsExpiryAndValidFalse() throws Exception {
        TestUser user = registerAndLogin(null);

        JsonNode data = currentUser(user.cookie);

        assertThat(data.has("vipExpireTime")).isFalse();
        assertThat(data.path("validMember").asBoolean(true)).isFalse();
        assertThat(userMapper.selectById(user.id).getVipExpireTime()).isNull();
    }

    @Test
    void currentUser_bannedUserWithFutureExpiry_isNotValidMember() throws Exception {
        LocalDateTime expire = FIXED_NOW.plusDays(10);
        TestUser user = registerAndLogin(expire);
        setRole(user.id, UserRoleEnums.BAN);

        JsonNode data = currentUser(user.cookie);

        assertThat(data.path("validMember").asBoolean(true)).isFalse();
        assertThat(LocalDateTime.parse(data.path("vipExpireTime").asText())).isEqualTo(expire);
        assertThat(userMapper.selectById(user.id).getUserRole()).isEqualTo(UserRoleEnums.BAN.getCode());
    }

    @Test
    void currentUser_adminWithExpiredMembership_isNotAutomaticallyValidMember() throws Exception {
        LocalDateTime expire = FIXED_NOW.minusDays(180);
        TestUser admin = registerAndLogin(expire);
        setRole(admin.id, UserRoleEnums.ADMIN);

        JsonNode data = currentUser(admin.cookie);

        assertThat(data.path("validMember").asBoolean(true)).isFalse();
        User stored = userMapper.selectById(admin.id);
        assertThat(stored.getUserRole()).isEqualTo(UserRoleEnums.ADMIN.getCode());
        assertThat(stored.getVipExpireTime()).isEqualTo(expire);
    }

    @Test
    void login_returnsSameMembershipFieldsAsCurrentUser() throws Exception {
        LocalDateTime expire = FIXED_NOW.plusDays(10);
        TestUser user = registerAndLogin(expire);

        JsonNode data = login(user.account);

        assertThat(data.path("validMember").asBoolean()).isTrue();
        assertThat(LocalDateTime.parse(data.path("vipExpireTime").asText())).isEqualTo(expire);
    }

    @Test
    void listPrices_returnsOnlyEnabledPrices_inStableOrder() throws Exception {
        String currency = uniqueCurrency();
        MembershipPrice enabledLow = insertPrice(currency, 1, "MONTH", 1, 1);
        MembershipPrice enabledHigh = insertPrice(currency, 3, "YEAR", 12, 1);
        MembershipPrice disabled = insertPrice(currency, 2, "QUARTER", 3, 0);

        MvcResult result = mockMvc.perform(get("/membership/prices"))
            .andExpect(status().isOk())
            .andReturn();
        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        assertThat(body.path("code").asInt()).isEqualTo(200);
        JsonNode data = body.path("data");

        List<String> ids = new ArrayList<>();
        data.forEach(n -> ids.add(n.path("id").asText()));
        assertThat(ids).contains(enabledLow.getId().toString(), enabledHigh.getId().toString())
            .doesNotContain(disabled.getId().toString());
        for (String id : ids) {
            assertThat(priceMapper.selectById(Long.valueOf(id)).getStatus()).isEqualTo(1);
        }
        assertThat((long) data.size()).isEqualTo(priceMapper.selectCount(
            new LambdaQueryWrapper<MembershipPrice>().eq(MembershipPrice::getStatus, 1)));

        List<JsonNode> rows = new ArrayList<>();
        data.forEach(rows::add);
        assertThat(rows).isSortedAccordingTo(Comparator
            .<JsonNode>comparingInt(n -> n.path("levelId").asInt())
            .thenComparingInt(n -> n.path("durationValue").asInt())
            .thenComparingLong(n -> n.path("id").asLong()));
        JsonNode first = rows.stream().filter(n -> n.path("id").asText().equals(enabledLow.getId().toString()))
            .findFirst().orElseThrow();
        assertThat(first.path("currency").asText()).isEqualTo(currency);
        assertThat(first.path("durationType").asText()).isEqualTo("MONTH");
        assertThat(new BigDecimal(first.path("amount").asText())).isEqualByComparingTo("9.90");

        assertThat(priceMapper.selectById(enabledLow.getId()).getStatus()).isEqualTo(1);
        assertThat(priceMapper.selectById(enabledHigh.getId()).getStatus()).isEqualTo(1);
        assertThat(priceMapper.selectById(disabled.getId()).getStatus()).isEqualTo(0);
    }

    // ========== helpers ==========

    private record TestUser(long id, String account, Cookie cookie) {
    }

    private JsonNode currentUser(Cookie cookie) throws Exception {
        MvcResult result = mockMvc.perform(get("/user/me").cookie(cookie))
            .andExpect(status().isOk())
            .andReturn();
        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        assertThat(body.path("code").asInt()).isEqualTo(200);
        return body.path("data");
    }

    private JsonNode login(String account) throws Exception {
        MvcResult result = mockMvc.perform(post("/user/login")
                .header(HttpHeaders.USER_AGENT, USER_AGENT)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"userAccount":"%s","userPassword":"Passw0rd!"}
                    """.formatted(account)))
            .andExpect(status().isOk())
            .andReturn();
        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        assertThat(body.path("code").asInt()).isEqualTo(200);
        return body.path("data");
    }

    /** 注册并登录一个普通用户，再把会员到期时间直接写入数据库（null 表示从未购买）。 */
    private TestUser registerAndLogin(LocalDateTime vipExpireTime) throws Exception {
        String account = "acc_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        MvcResult registered = mockMvc.perform(post("/user/register")
                .header(HttpHeaders.USER_AGENT, USER_AGENT)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"userAccount":"%s","userPassword":"Passw0rd!","checkPassword":"Passw0rd!"}
                    """.formatted(account)))
            .andExpect(status().isOk())
            .andReturn();
        JsonNode body = objectMapper.readTree(registered.getResponse().getContentAsString());
        assertThat(body.path("code").asInt()).isEqualTo(200);
        long id = body.path("data").asLong();

        MvcResult loggedIn = mockMvc.perform(post("/user/login")
                .header(HttpHeaders.USER_AGENT, USER_AGENT)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"userAccount":"%s","userPassword":"Passw0rd!"}
                    """.formatted(account)))
            .andExpect(status().isOk())
            .andReturn();
        Cookie cookie = loggedIn.getResponse().getCookie(SA_TOKEN_NAME);
        assertThat(cookie).isNotNull();

        if (vipExpireTime != null) {
            User update = new User();
            update.setId(id);
            update.setVipExpireTime(vipExpireTime);
            userMapper.updateById(update);
        }
        return new TestUser(id, account, cookie);
    }

    private void setRole(long userId, UserRoleEnums role) {
        User update = new User();
        update.setId(userId);
        update.setUserRole(role.getCode());
        userMapper.updateById(update);
    }

    private String uniqueCurrency() {
        return "T" + UUID.randomUUID().toString().replace("-", "").substring(0, 6).toUpperCase();
    }

    private MembershipPrice insertPrice(String currency, int levelId, String durationType, int durationValue, int status) {
        MembershipPrice price = new MembershipPrice();
        price.setLevelId(levelId);
        price.setDurationType(durationType);
        price.setDurationValue(durationValue);
        price.setCurrency(currency);
        price.setAmount(new BigDecimal("9.90"));
        price.setStatus(status);
        assertThat(priceMapper.insert(price)).isEqualTo(1);
        return price;
    }
}
