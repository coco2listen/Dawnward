package com.coco8talk.dawnward.question.mapper;

import com.coco8talk.dawnward.question.model.entity.QuestionBank;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 题库表数据库操作Mapper
 *
 * @author coco8talk
 * @description 针对表【question_bank(题库表)】的数据库操作Mapper
 * @createDate 2025-06-22 23:21:13
 * @Entity com.coco8talk.dawnward.question.model.entity.QuestionBank
 */
@Mapper
public interface QuestionBankMapper extends BaseMapper<QuestionBank> {

    /**
     * 对存活的题库行加共享锁（当前读）。必须在与它保护的写入相同的事务内调用。
     *
     * @param id 题库ID
     * @return 题库ID；题库不存在或已删除时为 null
     */
    @Select("select qb.id from question_bank qb where qb.id = #{id} and qb.deleted = 0 for share")
    Long lockByIdForShare(@Param("id") Long id);

    /**
     * 对存活的题库行加排他锁（当前读）。必须在与它保护的写入相同的事务内调用。
     *
     * @param id 题库ID
     * @return 题库ID；题库不存在或已删除时为 null
     */
    @Select("select qb.id from question_bank qb where qb.id = #{id} and qb.deleted = 0 for update")
    Long lockByIdForUpdate(@Param("id") Long id);
}




