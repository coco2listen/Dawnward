package com.coco8talk.dawnward.question.internal;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.coco8talk.dawnward.question.QuestionApi;
import com.coco8talk.dawnward.question.internal.persistence.Question;
import com.coco8talk.dawnward.question.internal.persistence.QuestionMapper;
import org.springframework.stereotype.Component;

/**
 * {@link QuestionApi} 的内部实现。
 * 合并了原 CommonService 的题目查询/审核逻辑，并新增题目点赞数维护。
 *
 * @author coco8talk
 */
@Component
public class QuestionApiImpl implements QuestionApi {

    private final QuestionMapper questionMapper;

    public QuestionApiImpl(QuestionMapper questionMapper) {
        this.questionMapper = questionMapper;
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
    }

    @Override
    public void incrementFavourCount(Long questionId, int delta) {
        if (questionId == null) {
            return;
        }
        questionMapper.incrementFavourNum(questionId, delta);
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
