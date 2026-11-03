package com.coco8talk.dawnward.question.convert;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.coco8talk.dawnward.question.model.entity.Question;
import com.coco8talk.dawnward.question.model.entity.QuestionReview;
import com.coco8talk.dawnward.question.model.vo.QuestionReviewVO;
import com.coco8talk.dawnward.question.model.vo.QuestionReviewWithDetailVO;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.ReportingPolicy;
import org.mapstruct.factory.Mappers;

import java.util.List;

/**
 * 题目审核MapStruct映射
 *
 * @author coco8talk
 * @since 2025/1/20
 */
@Mapper(unmappedTargetPolicy = ReportingPolicy.IGNORE)
public interface QuestionReviewConverter {
    
    QuestionReviewConverter INSTANCE = Mappers.getMapper(QuestionReviewConverter.class);
    
    /**
     * 实体转VO
     *
     * @param questionReview 待转换的实体
     * @return 转换结果
     */
    QuestionReviewVO entityToVo(QuestionReview questionReview);
    
    /**
     * 实体列表转VO列表
     *
     * @param questionReviewList 待转换的实体列表
     * @return 转换结果列表
     */
    List<QuestionReviewVO> entityListToVoList(List<QuestionReview> questionReviewList);
    
    /**
     * 实体分页转VO分页
     *
     * @param entityPage 待转换的实体分页
     * @return 转换结果
     */
    @Mapping(target = "pages", ignore = true)
    Page<QuestionReviewVO> entityPageToVoPage(Page<QuestionReview> entityPage);
    
    /**
     * Question转QuestionReviewWithDetailVO（待审题目，不对应审核记录）
     *
     * @param question 待审题目实体
     * @return 待审题目VO
     */
    @Mapping(target = "questionId", source = "id")
    @Mapping(target = "questionTitle", source = "title")
    @Mapping(target = "questionContent", source = "content")
    @Mapping(target = "questionAnswer", source = "answer")
    @Mapping(target = "questionTags", source = "tags")
    @Mapping(target = "questionDifficulty", source = "difficulty")
    @Mapping(target = "questionCreateTime", source = "createTime")
    QuestionReviewWithDetailVO questionToPendingVO(Question question);
}
