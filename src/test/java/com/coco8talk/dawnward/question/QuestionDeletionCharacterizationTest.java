package com.coco8talk.dawnward.question;

import at.favre.lib.crypto.bcrypt.BCrypt;
import com.coco8talk.dawnward.AbstractIntegrationTest;
import com.coco8talk.dawnward.auth.UserRoleEnums;
import com.coco8talk.dawnward.question.internal.bank.persistence.QuestionBank;
import com.coco8talk.dawnward.question.internal.bank.persistence.QuestionBankMapper;
import com.coco8talk.dawnward.shared.CommonConstant;
import com.coco8talk.dawnward.user.internal.persistence.User;
import com.coco8talk.dawnward.user.internal.persistence.UserMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Characterization test（Issue #16）：记录题目删除的两个 Unconfirmed 问题的实际行为。
 *
 * <p>断言锁定的是<b>现状</b>；若后续删除链路修复或唯一键/逻辑删除模型调整改变了这些行为，需同步更新本测试
 * （测试本身保留，不删除、不 {@code @Disabled}）。
 *
 * <p>两个场景中的题目都带题库关联，避免被“无题库关联时删除抛 500”这一独立缺陷（#17）掩盖。
 * 数据库最终状态用 {@link JdbcTemplate} 直接查询，绕过 {@code @TableLogic} 对已删行的过滤。
 */
@AutoConfigureMockMvc
class QuestionDeletionCharacterizationTest extends AbstractIntegrationTest {

    private static final String USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";
    private static final String PASSWORD = "Passw0rd123";

    @Autowired
    MockMvc mockMvc;
    @Autowired
    ObjectMapper objectMapper;
    @Autowired
    UserMapper userMapper;
    @Autowired
    QuestionBankMapper questionBankMapper;
    @Autowired
    JdbcTemplate jdbcTemplate;

    private final String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 8);

    /**
     * 场景一：{@code adminDeleteQuestion} 调用 {@code this.removeById(deleteQuestionDTO)}，传的是 DTO 而不是 id。
     *
     * <p>实际行为：<b>不失败</b>。管理员 {@code DELETE /questions/admin} 返回 HTTP 200 / {@code Result.code} 200，
     * 该题 {@code deleted = 1}（逻辑删除生效）。MyBatis-Plus 的 {@code removeById(Object)} 能从 DTO 中取出主键 id，
     * 故“传 DTO 而非 id”在当前版本并未导致删除失败，本场景<b>不能说明</b>是调用链问题（仅是不规范的传参方式）。
     */
    @Test
    void adminDeleteQuestion_passesDtoToRemoveById() throws Exception {
        User author = insertUser("aut", UserRoleEnums.NORMAL);
        User admin = insertUser("adm", UserRoleEnums.ADMIN);
        long bankId = insertBank(admin);
        long id = createQuestion(login(author), "adminDel-" + suffix, bankId);

        MvcResult result = mockMvc.perform(delete("/questions/admin")
            .cookie(login(admin)).header(HttpHeaders.USER_AGENT, USER_AGENT)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"id\":\"%d\"}".formatted(id))).andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(json(result).get("code").asInt()).isEqualTo(200);
        assertThat(deletedOf(id)).isEqualTo(1L);
    }

    /**
     * 场景二：创建同名题、删除、再创建同名题、再删除。
     *
     * <p>实际行为：<b>复现唯一键冲突</b>。四次请求依次为：创建 200/200、删除 200/200、再创建同名题 200/200
     * （唯一性校验只看未删除行）、再删除 <b>500/500</b>。第二次删除执行 {@code UPDATE question SET deleted=1 WHERE id=? AND deleted=0}
     * 时命中 {@code Duplicate entry '<title>' for key 'question.uk_title_deleted'}：第一行已是 {@code (title, 1)}，
     * 第二行同样被置为 {@code (title, 1)}。事务回滚，第一行 {@code deleted = 1}、第二行 {@code deleted = 0}。
     * 根因是 {@code uk_title_deleted} 的列注释“0-正常 其余为被删行id”与实际配置 {@code logic-delete-value: 1} 不一致，
     * 属唯一键/逻辑删除模型问题，而非调用链问题。
     */
    @Test
    void createDeleteCreateDeleteSameTitle_secondDeleteBehavior() throws Exception {
        User author = insertUser("aut", UserRoleEnums.NORMAL);
        long bankId = insertBank(author);
        Cookie cookie = login(author);
        String title = "dup-" + suffix;

        MvcResult create1 = createRaw(cookie, title, bankId);
        long first = json(create1).get("data").asLong();
        MvcResult delete1 = deleteRaw(cookie, first);
        MvcResult create2 = createRaw(cookie, title, bankId);
        long second = json(create2).get("data").asLong();
        MvcResult delete2 = deleteRaw(cookie, second);

        assertThat(create1.getResponse().getStatus()).isEqualTo(200);
        assertThat(json(create1).get("code").asInt()).isEqualTo(200);
        assertThat(delete1.getResponse().getStatus()).isEqualTo(200);
        assertThat(json(delete1).get("code").asInt()).isEqualTo(200);
        assertThat(create2.getResponse().getStatus()).isEqualTo(200);
        assertThat(json(create2).get("code").asInt()).isEqualTo(200);
        assertThat(deletedOf(first)).isEqualTo(1L);
        // 第二次删除触发 uk_title_deleted 冲突并回滚
        assertThat(delete2.getResponse().getStatus()).isEqualTo(500);
        assertThat(json(delete2).get("code").asInt()).isEqualTo(500);
        assertThat(deletedOf(first)).isEqualTo(1L);
        assertThat(deletedOf(second)).isEqualTo(0L);
    }

    // ========== helpers ==========

    private Long deletedOf(long id) {
        return jdbcTemplate.queryForObject("select deleted from question where id = ?", Long.class, id);
    }

    private long insertBank(User owner) {
        QuestionBank bank = new QuestionBank();
        bank.setTitle("bank-" + suffix + "-" + UUID.randomUUID().toString().substring(0, 6));
        bank.setCreateUserId(owner.getId());
        questionBankMapper.insert(bank);
        return bank.getId();
    }

    private MvcResult createRaw(Cookie cookie, String title, long bankId) throws Exception {
        return mockMvc.perform(post("/questions")
            .cookie(cookie).header(HttpHeaders.USER_AGENT, USER_AGENT)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"title\":\"%s\",\"content\":\"content\",\"answer\":\"answer\",\"difficulty\":1,\"questionBankId\":\"%d\"}"
                .formatted(title, bankId))).andReturn();
    }

    private long createQuestion(Cookie cookie, String title, long bankId) throws Exception {
        MvcResult result = createRaw(cookie, title, bankId);
        JsonNode body = json(result);
        assertThat(body.get("code").asInt()).as(body.toString()).isEqualTo(200);
        return body.get("data").asLong();
    }

    private MvcResult deleteRaw(Cookie cookie, long id) throws Exception {
        return mockMvc.perform(delete("/questions")
            .cookie(cookie).header(HttpHeaders.USER_AGENT, USER_AGENT)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"id\":\"%d\"}".formatted(id))).andReturn();
    }

    private JsonNode json(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private User insertUser(String prefix, UserRoleEnums role) {
        User user = new User();
        user.setUserAccount(prefix + "_" + suffix);
        user.setUserPassword(BCrypt.withDefaults().hashToString(CommonConstant.BCRYPT_ROUNDS, PASSWORD.toCharArray()));
        user.setUserRole(role.getCode());
        user.setUserName(prefix + " " + suffix);
        userMapper.insert(user);
        return user;
    }

    private Cookie login(User user) throws Exception {
        MvcResult result = mockMvc.perform(post("/user/login")
                .header(HttpHeaders.USER_AGENT, USER_AGENT)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"userAccount\":\"%s\",\"userPassword\":\"%s\"}".formatted(user.getUserAccount(), PASSWORD)))
            .andReturn();
        Cookie cookie = result.getResponse().getCookie("dawnward");
        assertNotNull(cookie, "login must set the Sa-Token session cookie");
        return cookie;
    }
}
