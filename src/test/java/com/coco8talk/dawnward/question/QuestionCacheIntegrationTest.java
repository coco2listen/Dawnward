package com.coco8talk.dawnward.question;

import com.coco8talk.dawnward.AbstractIntegrationTest;
import com.coco8talk.dawnward.question.model.entity.Question;
import com.coco8talk.dawnward.question.mapper.QuestionMapper;
import com.coco8talk.dawnward.question.service.QuestionViewSyncJob;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.springframework.transaction.support.TransactionSynchronizationManager;

import static com.coco8talk.dawnward.RedisTestSupport.spyValueOperations;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
class QuestionCacheIntegrationTest extends AbstractIntegrationTest {

    /** review_status = 1 表示已审核通过;只有通过的题目可读。 */
    private static final int REVIEW_STATUS_APPROVED = 1;

    @Autowired
    MockMvc mockMvc;

    @MockitoSpyBean
    QuestionMapper questionMapper;

    @Autowired
    QuestionViewSyncJob viewSyncJob;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    RedissonClient redisson;

    @MockitoSpyBean
    StringRedisTemplate redis;

    private final List<Long> questionIds = new ArrayList<>();

    @AfterEach
    void removeRedisFixtures() {
        for (Long id : questionIds) {
            redis.delete(List.of(detailKey(id), viewDeltaKey(id)));
        }
    }

    @Test
    void repeatedReadUsesCachedSnapshotAndViewSyncAccumulatesBothReads() throws Exception {
        Long questionId = seedApprovedQuestion();
        var mapperDelegate = mockingDetails(questionMapper).getMockCreationSettings().getDefaultAnswer();
        doAnswer(invocation -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            return mapperDelegate.answer(invocation);
        }).when(questionMapper).selectById(questionId);

        readViewCount(questionId, 0);
        readViewCount(questionId, 0);
        verify(questionMapper).selectById(questionId);
        assertThat(redis.opsForValue().get(viewDeltaKey(questionId))).isEqualTo("2");
        mockMvc.perform(post("/questions/search").contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"id":"%d","current":1,"pageSize":10}
                    """.formatted(questionId)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.records[0].id").value(questionId.toString()))
            .andExpect(jsonPath("$.data.records[0].viewNum").value(0));

        viewSyncJob.sync();
        readViewCount(questionId, 0);

        redis.delete(detailKey(questionId));
        readViewCount(questionId, 2);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void missingOrSoftDeletedQuestionReturnsAndCaches404(boolean softDeleted) throws Exception {
        long id = softDeleted ? seedApprovedQuestion() : 81_001L;
        if (softDeleted) {
            jdbc.update("update question set deleted = id where id = ?", id);
        } else {
            questionIds.add(id);
        }

        for (int read = 0; read < 2; read++) {
            mockMvc.perform(get("/questions/{id}", id))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value(404));
        }

        verify(questionMapper).selectById(id);
        assertThat(redis.getExpire(detailKey(id))).isBetween(25L, 30L);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 2})
    void unapprovedQuestionReturns403WithoutCaching(int reviewStatus) throws Exception {
        long id = seedQuestion(reviewStatus);

        for (int read = 0; read < 2; read++) {
            mockMvc.perform(get("/questions/{id}", id))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value(403));
        }

        verify(questionMapper, times(2)).selectById(id);
    }

    @Test
    void invalidQuestionIdIsRejectedBeforeLookup() throws Exception {
        mockMvc.perform(get("/questions/{id}", "-1"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value(400));
        verify(questionMapper, never()).selectById(any(Serializable.class));
    }

    @Test
    void viewIncrementFailureStillReturnsDetail() throws Exception {
        long id = seedApprovedQuestion();
        ValueOperations<String, String> values = spyValueOperations(redis);
        doThrow(new DataAccessResourceFailureException("view increment failed")).when(values)
            .increment(viewDeltaKey(id));

        readViewCount(id, 0);
    }

    @Test
    void concurrentColdReadsLoadTheQuestionOnce() throws Exception {
        long id = seedApprovedQuestion();
        CountDownLatch firstLoaded = new CountDownLatch(1);
        CountDownLatch releaseRead = new CountDownLatch(1);
        CountDownLatch secondStarted = new CountDownLatch(1);
        var mapperDelegate = mockingDetails(questionMapper).getMockCreationSettings().getDefaultAnswer();
        doAnswer(invocation -> {
            Object detail = mapperDelegate.answer(invocation);
            firstLoaded.countDown();
            assertThat(releaseRead.await(8, TimeUnit.SECONDS)).isTrue();
            return detail;
        }).when(questionMapper).selectById(id);

        var executor = Executors.newFixedThreadPool(2);
        try {
            var first = executor.submit(() -> {
                readViewCount(id, 0);
                return null;
            });
            try {
                assertThat(firstLoaded.await(5, TimeUnit.SECONDS)).isTrue();
                var second = executor.submit(() -> {
                    secondStarted.countDown();
                    readViewCount(id, 0);
                    return null;
                });
                assertThat(secondStarted.await(5, TimeUnit.SECONDS)).isTrue();
                releaseRead.countDown();
                first.get(8, TimeUnit.SECONDS);
                second.get(8, TimeUnit.SECONDS);
            } finally {
                releaseRead.countDown();
            }
        } finally {
            executor.shutdownNow();
        }
        verify(questionMapper).selectById(id);
    }

    @Test
    void coldReadReturns429WhenFillLockIsBusy() throws Exception {
        long id = seedApprovedQuestion();
        RLock lock = redisson.getLock("lock:cache:question:detail:" + id);

        var executor = Executors.newSingleThreadExecutor();
        try {
            lock.lock();
            try {
                executor.submit(() -> mockMvc.perform(get("/questions/{id}", id))
                    .andExpect(status().isTooManyRequests())
                    .andExpect(jsonPath("$.code").value(429))).get(8, TimeUnit.SECONDS);
                verify(questionMapper, never()).selectById(id);
            } finally {
                lock.unlock();
            }
        } finally {
            executor.shutdownNow();
        }
        readViewCount(id, 0);
    }

    private String detailKey(long id) {
        return "dawnward:cache:question:detail:" + id;
    }

    private String viewDeltaKey(long id) {
        return "dawnward:question:view:delta:" + id;
    }

    private void readViewCount(Long questionId, int expectedViews) throws Exception {
        mockMvc.perform(get("/questions/{id}", questionId.toString()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200))
            .andExpect(jsonPath("$.data.id").value(questionId.toString()))
            .andExpect(jsonPath("$.data.viewNum").value(expectedViews));
    }

    /**
     * 插入一条最小化的已审核、非 VIP 题目,作为详情读目标。
     *
     * @return 生成的题目 id
     */
    private Long seedApprovedQuestion() {
        return seedQuestion(REVIEW_STATUS_APPROVED);
    }

    private Long seedQuestion(int reviewStatus) {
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
        question.setReviewStatus(reviewStatus);
        questionMapper.insert(question);
        questionIds.add(question.getId());
        return question.getId();
    }
}
