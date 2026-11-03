package com.coco8talk.dawnward.interaction;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.coco8talk.dawnward.interaction.internal.persistence.UserThumb;
import com.coco8talk.dawnward.interaction.internal.persistence.UserThumbMapper;
import com.coco8talk.dawnward.question.internal.persistence.Question;
import org.springframework.beans.factory.annotation.Autowired;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;

/**
 * 点赞幂等:并发点赞恰好一次成功、其余 409;并发取消恰好一次删除;计数失败时回滚。
 * 具体场景见 {@link AbstractInteractionIdempotencyTest}。
 */
class ThumbIdempotencyTest extends AbstractInteractionIdempotencyTest {

    @Autowired
    UserThumbMapper userThumbMapper;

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
