package com.coco8talk.dawnward.question.mapper;

import com.coco8talk.dawnward.question.model.entity.Question;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * 题目表数据库操作Mapper
 *
 * @author coco8talk
 * @description 针对表【question(题目表)】的数据库操作Mapper
 * @createDate 2025-06-22 23:21:09
 * @Entity com.coco8talk.dawnward.question.model.entity.Question
 */
@Mapper
public interface QuestionMapper extends BaseMapper<Question> {
    
    /**
     * 查询题目Id列表，判断题目是否存在
     *
     * @param uniqueQuestionIds 题目Id列表
     * @return 存在的题目Id列表
    */
    @Select("<script>" +
            "select q.id from question q where q.deleted = 0 and q.id in " +
            "<foreach collection='uniqueQuestionIds' item='id' open='(' separator=',' close=')'>" +
            "#{id}" +
            "</foreach>" +
            "</script>")
    List<Long> selectExistsIds(List<Long> uniqueQuestionIds);

    /**
     * 调整题目点赞数（thumb_num += delta，下限为 0）。
     *
     * @param questionId 题目ID
     * @param delta      增量（可正可负）
     * @return 受影响行数
     */
    @Update("update question q set q.thumb_num = greatest(q.thumb_num + #{delta}, 0) where q.id = #{questionId} and q.deleted = 0")
    int incrementThumbNum(@Param("questionId") Long questionId, @Param("delta") int delta);

    /**
     * 调整题目收藏数（favour_num += delta，下限为 0）。
     *
     * @param questionId 题目ID
     * @param delta      增量（可正可负）
     * @return 受影响行数
     */
    @Update("update question q set q.favour_num = greatest(q.favour_num + #{delta}, 0) where q.id = #{questionId} and q.deleted = 0")
    int incrementFavourNum(@Param("questionId") Long questionId, @Param("delta") int delta);

    /**
     * 以期望版本为条件更新当前审核状态并推进版本。
     *
     * @return 受影响行数；0 表示版本已变化（被并发审核或编辑）
     */
    @Update("update question set review_status = #{reviewStatus}, version = version + 1 "
            + "where id = #{id} and version = #{version} and deleted = 0")
    int updateReviewStatusByVersion(@Param("id") Long id,
                                    @Param("version") Integer version,
                                    @Param("reviewStatus") int reviewStatus);

    /**
     * 原子自增题目浏览量(view_num += 1)。用 SQL 直接自增,避免读改写的丢失更新,
     * 并避免在缓存命中的详情读路径上额外触发 {@code selectById} 回库。
     *
     * @param questionId 题目ID
     * @return 受影响行数
     */
    @Update("update question q set q.view_num = ifnull(q.view_num, 0) + 1 where q.id = #{questionId} and q.deleted = 0")
    int incrementViewNum(@Param("questionId") Long questionId);

    /**
     * 按题目 ID 升序原子累加未删除题目的浏览量，每批最多 100 个题目。
     */
    int addViewDeltas(@Param("deltas") Map<Long, Long> deltas);

    /**
     * 按 ID 升序对存活的题目行加共享锁（当前读）。必须在与它保护的写入相同的事务内调用。
     *
     * @param ids 题目ID列表，不能为空
     * @return 仍然存活的题目ID，按 ID 升序
     */
    @Select("<script>" +
            "select q.id from question q where q.deleted = 0 and q.id in " +
            "<foreach collection='ids' item='id' open='(' separator=',' close=')'>#{id}</foreach> " +
            "order by q.id asc for share" +
            "</script>")
    List<Long> lockByIdsForShare(@Param("ids") Collection<Long> ids);

    /**
     * 按 ID 升序对存活的题目行加排他锁（当前读）。必须在与它保护的写入相同的事务内调用。
     *
     * @param ids 题目ID列表，不能为空
     * @return 仍然存活的题目ID，按 ID 升序
     */
    @Select("<script>" +
            "select q.id from question q where q.deleted = 0 and q.id in " +
            "<foreach collection='ids' item='id' open='(' separator=',' close=')'>#{id}</foreach> " +
            "order by q.id asc for update" +
            "</script>")
    List<Long> lockByIdsForUpdate(@Param("ids") Collection<Long> ids);
}
