package com.coco8talk.dawnward.question.provider;

import com.coco8talk.dawnward.question.constant.QuestionConstant;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.coco8talk.dawnward.question.api.QuestionApi;
import com.coco8talk.dawnward.question.model.entity.Question;
import com.coco8talk.dawnward.question.mapper.QuestionMapper;
import com.coco8talk.dawnward.question.service.CachedQuestionDetail;
import org.springframework.stereotype.Component;

/**
 * {@link QuestionApi} 的内部实现。
 * 合并了原 CommonService 的题目查询/审核逻辑，并新增题目点赞数维护。
 *
 * @author coco8talk
 */
@Component
public class QuestionApiProvider implements QuestionApi {

    private final QuestionMapper questionMapper;
    private final CachedQuestionDetail detailCache;

    public QuestionApiProvider(QuestionMapper questionMapper, CachedQuestionDetail detailCache) {
        this.questionMapper = questionMapper;
        this.detailCache = detailCache;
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
        if (questionMapper.incrementThumbNum(questionId, delta) > 0) {
            detailCache.invalidateCountAfterCommit(questionId);
        }
    }

    @Override
    public void incrementFavourCount(Long questionId, int delta) {
        if (questionId == null) {
            return;
        }
        if (questionMapper.incrementFavourNum(questionId, delta) > 0) {
            detailCache.invalidateCountAfterCommit(questionId);
        }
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
