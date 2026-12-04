package com.coco8talk.dawnward.question.service;

import com.coco8talk.dawnward.common.cache.DetailCacheWrites;
import com.coco8talk.dawnward.common.cache.DetailCaches;
import com.coco8talk.dawnward.question.constant.QuestionConstant;
import com.coco8talk.dawnward.question.convert.QuestionConverter;
import com.coco8talk.dawnward.question.mapper.QuestionMapper;
import com.coco8talk.dawnward.question.model.entity.Question;
import com.coco8talk.dawnward.question.model.vo.QuestionVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Objects;

@Component
@RequiredArgsConstructor
@Slf4j
public class CachedQuestionDetail {

    private final QuestionMapper questionMapper;
    private final DetailCacheWrites writes;

    @Cacheable(cacheNames = DetailCaches.QUESTION, sync = true)
    public QuestionVO loadApproved(Long id) {
        Question question = questionMapper.selectById(id);
        if (question == null) {
            return null;
        }
        if (!Objects.equals(QuestionConstant.REVIEW_STATUS_APPROVED, question.getReviewStatus())) {
            throw new UnapprovedQuestionException();
        }
        return QuestionConverter.INSTANCE.entityToVo(question);
    }

    public void invalidateCountAfterCommit(long id) {
        String questionId = Long.toString(id);
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            writes.evict(DetailCaches.QUESTION, questionId);
            return;
        }

        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                try {
                    // afterCommit 中事务同步仍然活跃，使用立即失效避免重新登记回调。
                    writes.evict(DetailCaches.QUESTION, questionId);
                } catch (RuntimeException e) {
                    log.error("提交后失效题目互动计数缓存失败，题目 ID {}", id, e);
                }
            }
        });
    }

    /** 未通过审核的题目不写入缓存，由详情接口返回 403。 */
    public static final class UnapprovedQuestionException extends RuntimeException {
        private UnapprovedQuestionException() {
            super(null, null, false, false);
        }
    }
}
