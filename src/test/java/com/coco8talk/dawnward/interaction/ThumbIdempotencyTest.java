package com.coco8talk.dawnward.interaction;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.coco8talk.dawnward.AbstractIntegrationTest;
import com.coco8talk.dawnward.auth.CurrentUserProvider;
import com.coco8talk.dawnward.interaction.internal.persistence.UserThumb;
import com.coco8talk.dawnward.interaction.internal.persistence.UserThumbMapper;
import com.coco8talk.dawnward.interaction.internal.service.UserThumbService;
import com.coco8talk.dawnward.question.internal.persistence.Question;
import com.coco8talk.dawnward.question.internal.persistence.QuestionMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.MockBean;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/**
 * 并发幂等:同一用户对同一题目并发点赞 N 次,最终 user_thumb 恰好 1 行、question.thumbNum 恰好 +1。
 *
 * <p>Redisson 分布式锁(拿不到即快速失败)把并发重复提交挡在写库之前;DB 侧
 * {@code uk_user_question} 唯一键是最终兜底。两者叠加保证幂等。
 * 通过 {@link MockBean} 固定"当前用户",使 16 个线程都以同一 userId 点赞同一题目。
 */
class ThumbIdempotencyTest extends AbstractIntegrationTest {

    private static final int CONCURRENCY = 16;
    private static final int REVIEW_STATUS_APPROVED = 1;
    private static final long FIXED_USER_ID = 9001L;

    @Autowired
    UserThumbService userThumbService;

    @Autowired
    QuestionMapper questionMapper;

    @Autowired
    UserThumbMapper userThumbMapper;

    @MockBean
    CurrentUserProvider currentUserProvider;

    @Test
    void concurrentThumb_isIdempotent() throws Exception {
        when(currentUserProvider.currentUserId()).thenReturn(FIXED_USER_ID);
        Long questionId = seedApprovedQuestion();

        ExecutorService pool = Executors.newFixedThreadPool(CONCURRENCY);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(CONCURRENCY);
        for (int i = 0; i < CONCURRENCY; i++) {
            pool.submit(() -> {
                try {
                    start.await();
                    userThumbService.thumbQuestion(questionId);
                } catch (Exception ignored) {
                    // 拿不到锁/已点赞的重复提交会抛业务异常,属预期,忽略即可
                } finally {
                    done.countDown();
                }
            });
        }
        start.countDown();                       // 16 线程同时起跑
        done.await(30, TimeUnit.SECONDS);        // 等全部完成
        pool.shutdown();

        // 断言:该 (user, question) 仅 1 行点赞记录
        Long thumbRows = userThumbMapper.selectCount(new LambdaQueryWrapper<UserThumb>()
            .eq(UserThumb::getUserId, FIXED_USER_ID)
            .eq(UserThumb::getQuestionId, questionId));
        assertThat(thumbRows).isEqualTo(1L);

        // 断言:题目 thumbNum 仅 +1
        Question question = questionMapper.selectById(questionId);
        assertThat(question.getThumbNum()).isEqualTo(1);
    }

    private Long seedApprovedQuestion() {
        Question question = new Question();
        question.setTitle("thumb-idem-" + System.nanoTime());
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
}
