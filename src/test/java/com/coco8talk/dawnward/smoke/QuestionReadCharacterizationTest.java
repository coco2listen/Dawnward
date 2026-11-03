package com.coco8talk.dawnward.smoke;

import com.coco8talk.dawnward.AbstractIntegrationTest;
import com.coco8talk.dawnward.question.internal.persistence.QuestionMapper;
import com.coco8talk.dawnward.question.internal.persistence.Question;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Characterization test for the "question detail read" hot path.
 *
 * <p>Locks the CURRENT observable behaviour of {@code GET /questions/{id}} so it stays
 * green after later refactor tasks move the read behind a module API:
 * <ul>
 *   <li>An approved question is reachable by id and returns HTTP 200.</li>
 *   <li>The body is the {@code ApiResponse} envelope ({@code code}/{@code data}/{@code message})
 *       with success {@code code == 200} and the requested id echoed back in {@code data}.</li>
 * </ul>
 *
 * <p>The data is seeded directly through {@link QuestionMapper} (review status = approved,
 * non-VIP) because only approved questions are readable, and the register/login flow only
 * yields a normal-role user that cannot create approved questions.
 *
 * <p>Paths omit the {@code /api} context-path on purpose: MockMvc dispatches below the
 * servlet context-path, matching {@code @RequestMapping("/questions")} directly.
 */
@AutoConfigureMockMvc
class QuestionReadCharacterizationTest extends AbstractIntegrationTest {

    /** review_status = 1 means approved; only approved questions are readable. */
    private static final int REVIEW_STATUS_APPROVED = 1;

    @Autowired
    MockMvc mockMvc;

    @Autowired
    QuestionMapper questionMapper;

    @Test
    void getApprovedQuestionById_returns200_successEnvelope() throws Exception {
        Long questionId = seedApprovedQuestion();

        mockMvc.perform(get("/questions/{id}", questionId.toString()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200))
            .andExpect(jsonPath("$.data").exists())
            // id is serialized as a String (ToStringSerializer) to avoid big-number precision loss
            .andExpect(jsonPath("$.data.id").value(questionId.toString()));
    }

    /**
     * Inserts a minimal approved, non-VIP question so the read endpoint has a target.
     *
     * @return the generated question id
     */
    private Long seedApprovedQuestion() {
        Question question = new Question();
        question.setTitle("characterization-read-" + System.nanoTime());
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
