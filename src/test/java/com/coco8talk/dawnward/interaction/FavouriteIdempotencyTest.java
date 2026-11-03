package com.coco8talk.dawnward.interaction;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.coco8talk.dawnward.interaction.internal.persistence.UserFavourite;
import com.coco8talk.dawnward.interaction.internal.persistence.UserFavouriteMapper;
import com.coco8talk.dawnward.question.internal.persistence.Question;
import org.springframework.beans.factory.annotation.Autowired;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;

/**
 * 收藏幂等:并发收藏恰好一次成功、其余 409;并发取消恰好一次删除;计数失败时回滚。
 * 具体场景见 {@link AbstractInteractionIdempotencyTest}。
 */
class FavouriteIdempotencyTest extends AbstractInteractionIdempotencyTest {

    @Autowired
    UserFavouriteMapper userFavouriteMapper;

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
