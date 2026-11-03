package com.coco8talk.dawnward.question;

import at.favre.lib.crypto.bcrypt.BCrypt;
import com.coco8talk.dawnward.AbstractIntegrationTest;
import com.coco8talk.dawnward.auth.api.UserRoleEnums;
import com.coco8talk.dawnward.common.constant.CommonConstant;
import com.coco8talk.dawnward.question.mapper.QuestionBankMapper;
import com.coco8talk.dawnward.question.mapper.QuestionMapper;
import com.coco8talk.dawnward.question.model.entity.Question;
import com.coco8talk.dawnward.question.model.entity.QuestionBank;
import com.coco8talk.dawnward.user.mapper.UserMapper;
import com.coco8talk.dawnward.user.model.entity.User;
import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * 题库-题目关联相关集成测试的共用夹具：造数据、发 HTTP 请求、读取响应与数据库最终状态。
 *
 * <p>不带任何 {@code @MockitoSpyBean}，子类不声明 spy 时共用同一份 Spring 上下文。
 * 每个用例用唯一题库与题目自造数据，不清理共享库；数据库状态用 {@link JdbcTemplate} 断言
 * （绕过 {@code @TableLogic} 过滤）。
 */
@AutoConfigureMockMvc
abstract class AbstractQuestionBankRelationTest extends AbstractIntegrationTest {

    static final String USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";
    static final String SA_TOKEN_NAME = "dawnward";
    static final String PASSWORD = "Passw0rd123";
    static final int APPROVED = 1;

    @Autowired
    MockMvc mockMvc;
    @Autowired
    UserMapper userMapper;
    @Autowired
    QuestionMapper questionMapper;
    @Autowired
    QuestionBankMapper questionBankMapper;
    @Autowired
    JdbcTemplate jdbcTemplate;

    /** HTTP 状态码、{@code ApiResponse.code} 与消息。 */
    record Outcome(int status, int code, String message) {
    }

    // ========== 数据夹具 ==========

    User insertAdmin() {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        User user = new User();
        user.setUserAccount("adm_" + suffix);
        user.setUserPassword(BCrypt.withDefaults().hashToString(CommonConstant.BCRYPT_ROUNDS, PASSWORD.toCharArray()));
        user.setUserRole(UserRoleEnums.ADMIN.getCode());
        user.setUserName("adm " + suffix);
        userMapper.insert(user);
        return user;
    }

    Cookie login(User user) throws Exception {
        MvcResult result = mockMvc.perform(post("/user/login")
                .header(HttpHeaders.USER_AGENT, USER_AGENT)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"userAccount":"%s","userPassword":"%s"}
                    """.formatted(user.getUserAccount(), PASSWORD)))
            .andReturn();
        assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isEqualTo(200);
        Cookie cookie = result.getResponse().getCookie(SA_TOKEN_NAME);
        assertThat(cookie).isNotNull();
        return cookie;
    }

    long seedBank(User owner) {
        QuestionBank bank = new QuestionBank();
        bank.setTitle("rel-bank-" + UUID.randomUUID());
        bank.setDescription("desc");
        bank.setCreateUserId(owner.getId());
        questionBankMapper.insert(bank);
        return bank.getId();
    }

    long seedQuestion(User owner) {
        String token = UUID.randomUUID().toString().replace("-", "");
        Question question = new Question();
        question.setTitle("rel-q-" + token);
        question.setContent("content " + token);
        question.setAnswer("answer " + token);
        question.setCreateUserId(owner.getId());
        question.setTags(List.of("rel"));
        question.setDifficulty(1);
        question.setViewNum(0);
        question.setThumbNum(0);
        question.setFavourNum(0);
        question.setNeedVip(0);
        question.setReviewStatus(APPROVED);
        questionMapper.insert(question);
        return question.getId();
    }

    /** 直接写入一条关联行，绕过业务校验。 */
    void relate(long bankId, long questionId, long createUserId) {
        jdbcTemplate.update("insert into question_bank_question (id, question_bank_id, question_id, create_user_id) "
            + "values (?, ?, ?, ?)", ThreadLocalRandom.current().nextLong(1L << 40, Long.MAX_VALUE),
            bankId, questionId, createUserId);
    }

    // ========== HTTP 入口 ==========

    Outcome addBatch(Cookie admin, long bankId, long... questionIds) throws Exception {
        return outcome(mockMvc.perform(post("/question-bank-relations/banks/{id}/questions/batch", String.valueOf(bankId))
            .cookie(admin).contentType(MediaType.APPLICATION_JSON).content(jsonArray(questionIds))).andReturn());
    }

    Outcome removeBatch(Cookie admin, long bankId, long... questionIds) throws Exception {
        return outcome(mockMvc.perform(delete("/question-bank-relations/banks/{id}/questions/batch", String.valueOf(bankId))
            .cookie(admin).contentType(MediaType.APPLICATION_JSON).content(jsonArray(questionIds))).andReturn());
    }

    Outcome deleteBank(Cookie admin, String idJson) throws Exception {
        return outcome(mockMvc.perform(delete("/question-banks/admin")
            .cookie(admin).contentType(MediaType.APPLICATION_JSON).content("{" + idJson + "}")).andReturn());
    }

    Outcome deleteBank(Cookie admin, long bankId) throws Exception {
        return deleteBank(admin, "\"id\":\"" + bankId + "\"");
    }

    Outcome deleteQuestion(Cookie admin, long questionId) throws Exception {
        return outcome(mockMvc.perform(delete("/questions/admin").cookie(admin)
            .contentType(MediaType.APPLICATION_JSON).content("{\"id\":\"%d\"}".formatted(questionId))).andReturn());
    }

    Outcome batchDeleteQuestions(Cookie admin, long... questionIds) throws Exception {
        return outcome(mockMvc.perform(delete("/questions/admin/batch").cookie(admin)
            .contentType(MediaType.APPLICATION_JSON).content(jsonArray(questionIds))).andReturn());
    }

    Outcome getBankDetail(long bankId) throws Exception {
        return outcome(mockMvc.perform(get("/question-banks/{id}", String.valueOf(bankId))).andReturn());
    }

    static Outcome outcome(MvcResult result) throws Exception {
        String body = result.getResponse().getContentAsString();
        Integer code = JsonPath.read(body, "$.code");
        String message = JsonPath.read(body, "$.message");
        return new Outcome(result.getResponse().getStatus(), code, message);
    }

    private static String jsonArray(long... ids) {
        return "[" + String.join(",", Arrays.stream(ids).mapToObj(String::valueOf).toList()) + "]";
    }

    // ========== 数据库最终状态 ==========

    long relationCount(long bankId) {
        return jdbcTemplate.queryForObject(
            "select count(*) from question_bank_question where question_bank_id = ?", Long.class, bankId);
    }

    List<Long> relatedQuestionIds(long bankId) {
        return jdbcTemplate.queryForList(
            "select question_id from question_bank_question where question_bank_id = ? order by question_id",
            Long.class, bankId);
    }

    long bankDeleted(long bankId) {
        return jdbcTemplate.queryForObject("select deleted from question_bank where id = ?", Long.class, bankId);
    }

    long questionDeleted(long questionId) {
        return jdbcTemplate.queryForObject("select deleted from question where id = ?", Long.class, questionId);
    }

    /** 指向已软删除或不存在的题库、题目的关联行数，只统计传入的题库与题目（两个列表都不能为空）。 */
    long orphanRelations(List<Long> bankIds, List<Long> questionIds) {
        Object[] args = Stream.concat(bankIds.stream(), questionIds.stream()).toArray();
        return jdbcTemplate.queryForObject(
            "select count(*) from question_bank_question qbq "
                + "left join question_bank qb on qb.id = qbq.question_bank_id "
                + "left join question q on q.id = qbq.question_id "
                + "where (qbq.question_bank_id in (" + placeholders(bankIds.size()) + ") "
                + "or qbq.question_id in (" + placeholders(questionIds.size()) + ")) "
                + "and (qb.id is null or qb.deleted <> 0 or q.id is null or q.deleted <> 0)",
            Long.class, args);
    }

    private static String placeholders(int count) {
        return String.join(",", Collections.nCopies(count, "?"));
    }
}
