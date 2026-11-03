package com.coco8talk.dawnward.question.mapper;

import com.coco8talk.dawnward.question.model.entity.QuestionBankQuestion;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.coco8talk.dawnward.question.api.QuestionForBankVO;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 题库-题目关联表数据库操作Mapper
 *
 * @author coco8talk
 * @description 针对表【question_bank_question(题库-题目关联表)】的数据库操作Mapper
 * @createDate 2025-06-22 23:21:17
 * @Entity com.coco8talk.dawnward.question.model.entity.QuestionBankQuestion
 */
@Mapper
public interface QuestionBankQuestionMapper extends BaseMapper<QuestionBankQuestion> {
    
    /**
     * 查询题库-题目关联表中存在的题目Id列表
     *
     * @param existsQuestionIds 题目Id列表
    * @return 存在的题目Id列表
    */
    @Select("<script>" +
            "select id from question_bank_question where question_id in " +
            "<foreach collection='existsQuestionIds' item='id' open='(' separator=',' close=')'>" +
            "#{id}" +
            "</foreach>" +
            "</script>")
    List<Long> listExistsQbqIdsByQuestionIds(List<Long> existsQuestionIds);

    /**
     * 分页查询题库内的可见题目(已通过且未删除),按关联顺序升序、关联ID升序决胜。
     *
     * @param page           分页参数;总数与记录来自同一过滤结果
     * @param questionBankId 题库ID
     * @return 分页结果
     */
    Page<QuestionForBankVO> selectVisibleQuestionsByBankId(Page<QuestionForBankVO> page,
                                                           @Param("questionBankId") Long questionBankId);

    /**
     * 用当前读检查题库是否还有关联行。必须在与它保护的写入相同的事务内调用。
     *
     * @param questionBankId 题库ID
     * @return 任意一条关联ID；没有关联时为 null
     */
    @Select("select qbq.id from question_bank_question qbq where qbq.question_bank_id = #{questionBankId} "
        + "limit 1 for share")
    Long selectAnyIdByBankIdForShare(@Param("questionBankId") Long questionBankId);

    /**
     * 按题目ID直接删除关联，删除 0 行属于正常情况。
     *
     * @param questionIds 题目ID列表，不能为空
     * @return 删除的行数
     */
    @Delete("<script>" +
            "delete from question_bank_question where question_id in " +
            "<foreach collection='questionIds' item='id' open='(' separator=',' close=')'>" +
            "#{id}" +
            "</foreach>" +
            "</script>")
    int deleteByQuestionIds(@Param("questionIds") List<Long> questionIds);
}
