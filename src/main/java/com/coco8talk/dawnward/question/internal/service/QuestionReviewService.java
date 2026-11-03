package com.coco8talk.dawnward.question.internal.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.IService;
import com.coco8talk.dawnward.common.response.ApiResponse;
import com.coco8talk.dawnward.question.internal.model.dto.QueryQuestionReviewDTO;
import com.coco8talk.dawnward.question.internal.model.dto.ReviewQuestionDTO;
import com.coco8talk.dawnward.question.internal.persistence.QuestionReview;
import com.coco8talk.dawnward.question.internal.model.vo.QuestionReviewVO;
import com.coco8talk.dawnward.question.internal.model.vo.QuestionReviewWithDetailVO;

/**
 * 题目审核service层
 *
 * @author coco8talk
 * @description 针对表【question_review(题目审核表)】的数据库操作Service
 * @createDate 2025-07-05 19:58:33
 */
public interface QuestionReviewService extends IService<QuestionReview> {
    
    /**
     * 审核题目（管理员）
     *
     * @param reviewQuestionDTO 审核信息
     * @return 审核结果
     */
    ApiResponse<Boolean> reviewQuestion(ReviewQuestionDTO reviewQuestionDTO);
    
    /**
     * 根据题目ID查询审核记录
     *
     * @param questionId 题目ID
     * @return 审核记录
     */
    ApiResponse<QuestionReviewVO> getReviewByQuestionId(Long questionId);
    
    /**
     * 分页查询审核记录（管理员）
     *
     * @param queryQuestionReviewDTO 查询条件
     * @return 审核记录分页
     */
    ApiResponse<Page<QuestionReviewVO>> adminQueryReviewPage(QueryQuestionReviewDTO queryQuestionReviewDTO);
    
    /**
     * 获取待审核题目数量
     *
     * @return 待审核题目数量
     */
    ApiResponse<Long> getPendingReviewCount();
    
    /**
     * 获取待审核题目列表（包含题目详细信息）
     *
     * @param current  当前页
     * @param pageSize 页面大小
     * @return 待审核题目分页列表
     */
    ApiResponse<Page<QuestionReviewWithDetailVO>> getPendingReviewList(Integer current, Integer pageSize);
}
