package com.coco8talk.dawnward.question.provider;

import com.coco8talk.dawnward.question.constant.QuestionConstant;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.coco8talk.dawnward.question.api.QuestionApi;
import com.coco8talk.dawnward.question.model.entity.Question;
import com.coco8talk.dawnward.question.mapper.QuestionMapper;
import com.coco8talk.dawnward.common.cache.MultiLevelCache;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

/**
 * {@link QuestionApi} 的内部实现。
 * 合并了原 CommonService 的题目查询/审核逻辑，并新增题目点赞数维护。
 *
 * @author coco8talk
 */
@Component
public class QuestionApiProvider implements QuestionApi {

    private static final String DETAIL_KEY_PREFIX = "question:detail:";

    private final QuestionMapper questionMapper;
    private final MultiLevelCache questionDetailCache;

    public QuestionApiProvider(QuestionMapper questionMapper,
                           @Qualifier("questionDetailCache") MultiLevelCache questionDetailCache) {
        this.questionMapper = questionMapper;
        this.questionDetailCache = questionDetailCache;
    }

    @Override
    public boolean exists(Long questionId) {
        if (questionId == null) {
            return false;
        }
        return questionMapper.selectById(questionId) != null;
    }

    @Override
    public boolean isApproved(Long questionId) {
        if (questionId == null) {
            return false;
        }
        // 题目存在 且 reviewStatus == APPROVED
        LambdaQueryWrapper<Question> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(Question::getId, questionId)
               .eq(Question::getReviewStatus, QuestionConstant.REVIEW_STATUS_APPROVED);
        return questionMapper.selectCount(wrapper) > 0;
    }

    @Override
    public void incrementThumbCount(Long questionId, int delta) {
        if (questionId == null) {
            return;
        }
        questionMapper.incrementThumbNum(questionId, delta);
        // 计数随调用方事务提交后失效详情缓存,回滚则保留
        questionDetailCache.evictAfterCommit(DETAIL_KEY_PREFIX + questionId);
    }

    @Override
    public void incrementFavourCount(Long questionId, int delta) {
        if (questionId == null) {
            return;
        }
        questionMapper.incrementFavourNum(questionId, delta);
        questionDetailCache.evictAfterCommit(DETAIL_KEY_PREFIX + questionId);
    }

    @Override
    public int getThumbCount(Long questionId) {
        if (questionId == null) {
            return 0;
        }
        Question question = questionMapper.selectById(questionId);
        if (question == null || question.getThumbNum() == null) {
            return 0;
        }
        return question.getThumbNum();
    }

    @Override
    public int getFavourCount(Long questionId) {
        if (questionId == null) {
            return 0;
        }
        Question question = questionMapper.selectById(questionId);
        if (question == null || question.getFavourNum() == null) {
            return 0;
        }
        return question.getFavourNum();
    }
}
