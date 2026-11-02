package com.coco8talk.dawnward.smoke;

import com.coco8talk.dawnward.AbstractIntegrationTest;
import com.coco8talk.dawnward.question.internal.persistence.QuestionMapper;
import com.coco8talk.dawnward.question.internal.persistence.Question;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Characterization test for the "thumb / 点赞" write hot path.
 *
 * <p>Locks the CURRENT observable behaviour of {@code POST /thumbs/questions/{questionId}}:
 * <ul>
 *   <li>A logged-in user thumbing an approved question gets the success {@code Result}
 *       envelope ({@code code == 200}, {@code data == true}).</li>
 *   <li>The side effect direction holds: {@code question.thumbNum} increases by exactly 1.</li>
 * </ul>
 *
 * <p>Today the service writes the thumb record AND increments {@code question.thumbNum} in the
 * same call. Task 13 will move the {@code +1} behind {@code QuestionApi.incrementThumbCount}
 * but must preserve the effect, so the assertions here are behaviour-level (envelope + delta),
 * not implementation-level.
 *
 * <p>Auth reuses the AuthSmokeTest register+login approach; the Sa-Token cookie produced by
 * login (token-name {@code dawnward}) is captured and replayed on the
 * thumb request so {@code getLonginUserInfo()} resolves the session.
 *
 * <p>Paths omit the {@code /api} context-path on purpose: MockMvc dispatches below the servlet
 * context-path, matching the controller {@code @RequestMapping} values directly.
 *
 * <p>Idle Redisson connections are kept alive by {@code RedissonConfig.pingConnectionInterval},
 * so the register flow's lock acquisition stays reliable even when this test runs after a long
 * prior test in the same JVM fork — no per-test Redis warm-up is needed.
 */
@AutoConfigureMockMvc
class ThumbCharacterizationTest extends AbstractIntegrationTest {

    /** review_status = 1 means approved; only approved questions can be thumbed. */
    private static final int REVIEW_STATUS_APPROVED = 1;

    /** Login derives the device from User-Agent and rejects requests without one. */
    private static final String USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";

    /** Sa-Token token-name (also the cookie name) from application.yml. */
    private static final String SA_TOKEN_NAME = "dawnward";

    @Autowired
    MockMvc mockMvc;

    @Autowired
    QuestionMapper questionMapper;

    @Test
    void thumbApprovedQuestion_returnsSuccess_andIncrementsThumbNumByOne() throws Exception {
        Cookie authCookie = registerAndLogin("thumb_user");
        Long questionId = seedApprovedQuestion();
        int before = questionMapper.selectById(questionId).getThumbNum();

        mockMvc.perform(post("/thumbs/questions/{questionId}", questionId.toString())
                .cookie(authCookie)
                .header(HttpHeaders.USER_AGENT, USER_AGENT))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200))
            .andExpect(jsonPath("$.data").value(true));

        int after = questionMapper.selectById(questionId).getThumbNum();
        assertEquals(before + 1, after, "thumbNum should increase by exactly 1 after a thumb");
    }

    /**
     * Registers a fresh account and logs it in, returning the Sa-Token session cookie.
     * The Redis connection is already verified live by {@link #warmUpRedisConnection()}, so the
     * register lock acquisition succeeds on the first attempt.
     */
    private Cookie registerAndLogin(String account) throws Exception {
        int registerCode = performRegister(account);
        assertEquals(200, registerCode, "register must succeed");

        String login = """
            {"userAccount":"%s","userPassword":"Passw0rd!"}
            """.formatted(account);
        MvcResult loginResult = mockMvc.perform(post("/user/login")
                .header(HttpHeaders.USER_AGENT, USER_AGENT)
                .contentType(MediaType.APPLICATION_JSON).content(login))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200))
            .andReturn();

        Cookie tokenCookie = loginResult.getResponse().getCookie(SA_TOKEN_NAME);
        assertNotNull(tokenCookie, "login must set the Sa-Token session cookie");
        return tokenCookie;
    }

    /**
     * Performs one register request for the given account and returns the {@code Result.code}
     * from the JSON body (the controller wraps even failures in the {@code Result} envelope at
     * HTTP 200/500, so the envelope code is the meaningful signal).
     */
    private int performRegister(String account) throws Exception {
        String registerBody = """
            {"userAccount":"%s","userPassword":"Passw0rd!","checkPassword":"Passw0rd!"}
            """.formatted(account);
        MvcResult result = mockMvc.perform(post("/user/register")
                .header(HttpHeaders.USER_AGENT, USER_AGENT)
                .contentType(MediaType.APPLICATION_JSON).content(registerBody))
            .andReturn();
        return com.jayway.jsonpath.JsonPath.parse(result.getResponse().getContentAsString())
            .read("$.code", Integer.class);
    }

    /**
     * Inserts a minimal approved, non-VIP question with thumbNum = 0 as the thumb target.
     *
     * @return the generated question id
     */
    private Long seedApprovedQuestion() {
        Question question = new Question();
        question.setTitle("characterization-thumb-" + System.nanoTime());
        question.setContent("characterization content");
        question.setAnswer("characterization answer");
        question.setCreateUserId(1L);
        question.setTags(List.of("characterization"));
        question.setDifficulty(1);
        question.setViewNum(0);
        question.setThumbNum(0);
        question.setFavourNum(0);
        question.setNeedVip(0);
        question.setReviewStatus(REVIEW_STATUS_APPROVED);
        questionMapper.insert(question);
        return question.getId();
    }
}
