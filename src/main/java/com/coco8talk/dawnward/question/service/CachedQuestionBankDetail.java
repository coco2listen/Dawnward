package com.coco8talk.dawnward.question.service;

import com.coco8talk.dawnward.common.cache.DetailCaches;
import com.coco8talk.dawnward.question.convert.QuestionBankConverter;
import com.coco8talk.dawnward.question.mapper.QuestionBankMapper;
import com.coco8talk.dawnward.question.model.entity.QuestionBank;
import com.coco8talk.dawnward.question.model.vo.QuestionBankDetailVO;
import com.coco8talk.dawnward.user.api.UserApi;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

/** 题库基础详情缓存，题目分页由调用方实时查询。 */
@Service
@RequiredArgsConstructor
public class CachedQuestionBankDetail {

    private final QuestionBankMapper questionBankMapper;
    private final UserApi userApi;

    @Cacheable(cacheNames = DetailCaches.QUESTION_BANK, sync = true)
    public QuestionBankDetailVO load(Long bankId) {
        QuestionBank bank = questionBankMapper.selectById(bankId);
        if (bank == null) {
            return null;
        }

        QuestionBankDetailVO detail = QuestionBankConverter.INSTANCE.entityToVo(bank);
        if (bank.getCreateUserId() != null) {
            detail.setUserVO(userApi.getById(bank.getCreateUserId()));
        }
        return detail;
    }

    /** 活跃事务中的调用由缓存管理器推迟到提交后执行。 */
    @CacheEvict(cacheNames = DetailCaches.QUESTION_BANK)
    public void evict(Long bankId) {
    }
}
