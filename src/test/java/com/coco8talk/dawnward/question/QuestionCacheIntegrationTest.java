package com.coco8talk.dawnward.question;

import com.coco8talk.dawnward.AbstractIntegrationTest;
import com.coco8talk.dawnward.question.model.entity.Question;
import com.coco8talk.dawnward.question.mapper.QuestionMapper;
import com.coco8talk.dawnward.common.cache.MultiLevelCache;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 验证 {@code GET /questions/{id}} 详情读经过多级缓存:第二次读应命中缓存,
 * 不再回库({@code QuestionMapper.selectById} 仅被调用一次)。
 *
 * <p>用 {@link MockitoSpyBean} 包裹 {@link QuestionMapper} 统计回库次数。缓存键在测试前
 * 主动 evict,保证用例隔离(避免上一次运行残留的远端/本地缓存污染本次断言)。
 */
@AutoConfigureMockMvc
class QuestionCacheIntegrationTest extends AbstractIntegrationTest {

    /** review_status = 1 表示已审核通过;只有通过的题目可读。 */
    private static final int REVIEW_STATUS_APPROVED = 1;

    @Autowired
    MockMvc mockMvc;

    @MockitoSpyBean
    QuestionMapper questionMapper;

    @Autowired
    MultiLevelCache questionDetailCache;

    @Test
    void secondReadHitsCache() throws Exception {
        Long questionId = seedApprovedQuestion();
        // 隔离:清掉可能残留的缓存键,确保从 DB 起算
        questionDetailCache.evict("question:detail:" + questionId);

        // 第一次读:回库 + 写缓存
        mockMvc.perform(get("/questions/{id}", questionId.toString()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200))
            .andExpect(jsonPath("$.data.id").value(questionId.toString()));

        // 第二次读:应命中缓存,不再回库
        mockMvc.perform(get("/questions/{id}", questionId.toString()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200))
            .andExpect(jsonPath("$.data.id").value(questionId.toString()));

        // selectById 只应被调用一次(第二次走缓存)
        verify(questionMapper, times(1)).selectById(eq(questionId));
    }

    /**
     * 插入一条最小化的已审核、非 VIP 题目,作为详情读目标。
     *
     * @return 生成的题目 id
     */
    private Long seedApprovedQuestion() {
        Question question = new Question();
        question.setTitle("cache-read-" + System.nanoTime());
        question.setContent("cache content");
        question.setAnswer("cache answer");
        question.setCreateUserId(1L);
        question.setTags(List.of("cache"));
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
