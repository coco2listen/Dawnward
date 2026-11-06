package com.coco8talk.dawnward.interaction;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.coco8talk.dawnward.interaction.model.entity.UserFavourite;
import com.coco8talk.dawnward.interaction.mapper.UserFavouriteMapper;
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
 * 收藏幂等:并发收藏恰好一次成功、其余 409;并发取消恰好一次删除;计数失败时回滚。
 * 具体场景见 {@link AbstractInteractionIdempotencyTest}。
 */
class FavouriteIdempotencyTest extends AbstractInteractionIdempotencyTest {

    @Autowired
    UserFavouriteMapper userFavouriteMapper;

    @Test
    void favourite_questionSoftDeletedBeforeCounterUpdate_favourNumUnchanged() throws Exception {
        Cookie cookie = registerAndLogin();
        Long questionId = seedApprovedQuestion();
        doAnswer(invocation -> {
            softDeleteQuestion(questionId);
            return invocation.callRealMethod();
        }).when(questionApi).incrementFavourCount(anyLong(), anyInt());

        send(post(basePath() + "/{id}", questionId.toString()), cookie);

        assertThat(rawCounter("favour_num", questionId)).isZero();
    }

    @Override
    String basePath() {
        return "/favourites/questions";
    }

    @Override
    long rowCount(Long questionId) {
        return userFavouriteMapper.selectCount(new LambdaQueryWrapper<UserFavourite>()
            .eq(UserFavourite::getQuestionId, questionId));
    }

    @Override
    int counter(Question question) {
        return question.getFavourNum();
    }

    @Override
    void failCounterIncrement() {
        doThrow(new IllegalStateException("注入:收藏计数失败")).when(questionApi).incrementFavourCount(anyLong(), anyInt());
    }
}
