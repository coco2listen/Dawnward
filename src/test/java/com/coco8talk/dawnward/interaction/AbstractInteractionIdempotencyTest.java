package com.coco8talk.dawnward.interaction;

import com.coco8talk.dawnward.AbstractIntegrationTest;
import com.coco8talk.dawnward.question.api.QuestionApi;
import com.coco8talk.dawnward.question.model.entity.Question;
import com.coco8talk.dawnward.question.mapper.QuestionMapper;
import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * 点赞/收藏幂等的 HTTP 级场景:以 {@code uk_user_id_question_id} 唯一键决定新增是否成功,
 * 取消以实际删除行数决定是否减计数,事务失败不留下记录与计数不一致的数据。
 *
 * <p>全部走 MockMvc(真实注册 + 登录拿 Sa-Token cookie),每个错误响应同时断言 HTTP 状态码与
 * {@code ApiResponse.code}。每个用例用唯一账号与题目自造数据,不清理共享库。
 * {@link QuestionApi} 用 {@link MockitoSpyBean} 包装,仅用于注入"插入之后计数失败"。
 */
@AutoConfigureMockMvc
abstract class AbstractInteractionIdempotencyTest extends AbstractIntegrationTest {

    private static final int CONCURRENCY = 16;
    private static final long AWAIT_SECONDS = 60;
    private static final int REVIEW_STATUS_APPROVED = 1;

    private static final String USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";

    /** Sa-Token token-name(同时是 cookie 名),见 application.yml。 */
    private static final String SA_TOKEN_NAME = "dawnward";

    @Autowired
    MockMvc mockMvc;

    @Autowired
    QuestionMapper questionMapper;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @MockitoSpyBean
    QuestionApi questionApi;

    private ExecutorService pool;

    @AfterEach
    void shutdownPool() throws InterruptedException {
        if (pool != null) {
            pool.shutdownNow();
            assertThat(pool.awaitTermination(10, TimeUnit.SECONDS)).as("线程池应在 10 秒内关闭").isTrue();
        }
    }

    /** 接口前缀,如 {@code /thumbs/questions}。 */
    abstract String basePath();

    /** 该题目下互动记录行数。 */
    abstract long rowCount(Long questionId);

    /** 题目上对应的计数列当前值。 */
    abstract int counter(Question question);

    /** 让对应的计数方法在被调用(此时记录已插入)时抛异常。 */
    abstract void failCounterIncrement();

    @Test
    void concurrentAdd_exactlyOneSucceeds_othersConflict() throws Exception {
        Cookie cookie = registerAndLogin();
        Long questionId = seedApprovedQuestion();

        List<Outcome> outcomes = fireConcurrently(() -> post(basePath() + "/{id}", questionId.toString()), cookie);

        assertThat(count(outcomes, 200)).as("成功次数:%s", outcomes).isEqualTo(1);
        assertThat(count(outcomes, 409)).as("冲突次数:%s", outcomes).isEqualTo(CONCURRENCY - 1);
        assertThat(outcomes).allSatisfy(o -> assertThat(o.status()).isEqualTo(o.code()));
        assertThat(rowCount(questionId)).isEqualTo(1L);
        assertThat(counter(questionMapper.selectById(questionId))).isEqualTo(1);
    }

    @Test
    void concurrentRemove_exactlyOneDeletes_counterDecrementsOnce() throws Exception {
        Cookie cookie = registerAndLogin();
        Long questionId = seedApprovedQuestion();
        assertThat(send(post(basePath() + "/{id}", questionId.toString()), cookie)).isEqualTo(new Outcome(200, 200, null));
        assertThat(counter(questionMapper.selectById(questionId))).isEqualTo(1);

        List<Outcome> outcomes = fireConcurrently(() -> delete(basePath() + "/{id}", questionId.toString()), cookie);

        assertThat(count(outcomes, 200)).as("成功次数:%s", outcomes).isEqualTo(1);
        assertThat(count(outcomes, 400)).as("失败次数:%s", outcomes).isEqualTo(CONCURRENCY - 1);
        assertThat(outcomes).allSatisfy(o -> assertThat(o.status()).isEqualTo(o.code()));
        assertThat(rowCount(questionId)).isZero();
        assertThat(counter(questionMapper.selectById(questionId))).isZero();
    }

    @Test
    void counterFailureAfterInsert_rollsBackRecord_andReturns500() throws Exception {
        Cookie cookie = registerAndLogin();
        Long questionId = seedApprovedQuestion();
        failCounterIncrement();

        Outcome outcome = send(post(basePath() + "/{id}", questionId.toString()), cookie);

        assertThat(outcome.error()).isNull();
        assertThat(outcome.status()).isEqualTo(500);
        assertThat(outcome.code()).isEqualTo(500);
        assertThat(rowCount(questionId)).as("插入应随事务回滚").isZero();
        assertThat(counter(questionMapper.selectById(questionId))).isZero();
    }

    /** 题目被软删除（deleted 写入行 ID）。 */
    void softDeleteQuestion(Long questionId) {
        jdbcTemplate.update("update question set deleted = id where id = ?", questionId);
    }

    /** 绕过 {@code @TableLogic} 读取题目计数列，已删除题目也能读到。 */
    long rawCounter(String column, Long questionId) {
        return jdbcTemplate.queryForObject("select " + column + " from question where id = ?", Long.class, questionId);
    }

    private List<Outcome> fireConcurrently(java.util.function.Supplier<MockHttpServletRequestBuilder> request,
                                           Cookie cookie) throws Exception {
        pool = Executors.newFixedThreadPool(CONCURRENCY);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(CONCURRENCY);
        List<java.util.concurrent.Future<Outcome>> futures = new ArrayList<>();
        for (int i = 0; i < CONCURRENCY; i++) {
            futures.add(pool.submit(() -> {
                try {
                    start.await();
                    return send(request.get(), cookie);
                } finally {
                    done.countDown();
                }
            }));
        }
        start.countDown();
        boolean finished = done.await(AWAIT_SECONDS, TimeUnit.SECONDS);
        assertThat(finished).as("所有并发任务应在 %s 秒内结束", AWAIT_SECONDS).isTrue();

        List<Outcome> outcomes = new ArrayList<>();
        for (java.util.concurrent.Future<Outcome> future : futures) {
            outcomes.add(future.get());
        }
        assertThat(outcomes).hasSize(CONCURRENCY);
        assertThat(outcomes).as("不应出现未预期异常").allSatisfy(o -> assertThat(o.error()).isNull());
        assertThat(outcomes).as("不应出现 500").noneMatch(o -> o.status() == 500 || o.code() == 500);
        return outcomes;
    }

    /** 发送一次请求,把结果(含异常)收集为 {@link Outcome},不吞异常。 */
    Outcome send(MockHttpServletRequestBuilder request, Cookie cookie) {
        try {
            MvcResult result = mockMvc.perform(request.cookie(cookie).header(HttpHeaders.USER_AGENT, USER_AGENT))
                .andReturn();
            int code = JsonPath.parse(result.getResponse().getContentAsString()).read("$.code", Integer.class);
            return new Outcome(result.getResponse().getStatus(), code, null);
        } catch (Exception e) {
            return new Outcome(-1, -1, e);
        }
    }

    private static long count(List<Outcome> outcomes, int status) {
        return outcomes.stream().filter(o -> o.status() == status && o.code() == status).count();
    }

    Cookie registerAndLogin() throws Exception {
        String account = "u" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        String register = """
            {"userAccount":"%s","userPassword":"Passw0rd!","checkPassword":"Passw0rd!"}
            """.formatted(account);
        MvcResult registered = mockMvc.perform(post("/user/register")
                .header(HttpHeaders.USER_AGENT, USER_AGENT)
                .contentType(MediaType.APPLICATION_JSON).content(register))
            .andReturn();
        assertThat(registered.getResponse().getStatus()).as(registered.getResponse().getContentAsString()).isEqualTo(200);

        String login = """
            {"userAccount":"%s","userPassword":"Passw0rd!"}
            """.formatted(account);
        MvcResult loggedIn = mockMvc.perform(post("/user/login")
                .header(HttpHeaders.USER_AGENT, USER_AGENT)
                .contentType(MediaType.APPLICATION_JSON).content(login))
            .andReturn();
        assertThat(loggedIn.getResponse().getStatus()).as(loggedIn.getResponse().getContentAsString()).isEqualTo(200);
        Cookie cookie = loggedIn.getResponse().getCookie(SA_TOKEN_NAME);
        assertThat(cookie).as("登录应下发 Sa-Token cookie").isNotNull();
        return cookie;
    }

    Long seedApprovedQuestion() {
        Question question = new Question();
        question.setTitle("interaction-idem-" + UUID.randomUUID());
        question.setContent("content");
        question.setAnswer("answer");
        question.setCreateUserId(1L);
        question.setTags(List.of("idem"));
        question.setDifficulty(1);
        question.setViewNum(0);
        question.setThumbNum(0);
        question.setFavourNum(0);
        question.setNeedVip(0);
        question.setReviewStatus(REVIEW_STATUS_APPROVED);
        questionMapper.insert(question);
        return question.getId();
    }

    /** 单次请求的结果:HTTP 状态码、{@code ApiResponse.code},或请求过程中抛出的异常。 */
    record Outcome(int status, int code, Exception error) {
    }
}
