package com.coco8talk.dawnward.interaction;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.coco8talk.dawnward.interaction.model.entity.UserThumb;
import com.coco8talk.dawnward.interaction.mapper.UserThumbMapper;
import com.coco8talk.dawnward.question.model.entity.Question;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * 点赞幂等:并发点赞恰好一次成功、其余 409;并发取消恰好一次删除;计数失败时回滚。
 * 具体场景见 {@link AbstractInteractionIdempotencyTest}。
 */
class ThumbIdempotencyTest extends AbstractInteractionIdempotencyTest {

    @Autowired
    UserThumbMapper userThumbMapper;

    @Test
    void thumb_questionSoftDeletedBeforeCounterUpdate_thumbNumUnchanged() throws Exception {
        Cookie cookie = registerAndLogin();
        Long questionId = seedApprovedQuestion();
        doAnswer(invocation -> {
            softDeleteQuestion(questionId);
            return invocation.callRealMethod();
        }).when(questionApi).incrementThumbCount(anyLong(), anyInt());

        send(post(basePath() + "/{id}", questionId.toString()), cookie);

        assertThat(rawCounter("thumb_num", questionId)).isZero();
    }

    @Override
    String basePath() {
        return "/thumbs/questions";
    }

    @Override
    long rowCount(Long questionId) {
        return userThumbMapper.selectCount(new LambdaQueryWrapper<UserThumb>()
            .eq(UserThumb::getQuestionId, questionId));
    }

    @Override
    int counter(Question question) {
        return question.getThumbNum();
    }

    @Override
    void failCounterIncrement() {
        doThrow(new IllegalStateException("注入:点赞计数失败")).when(questionApi).incrementThumbCount(anyLong(), anyInt());
    }
}
