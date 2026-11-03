package com.coco8talk.dawnward.user.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.coco8talk.dawnward.user.model.entity.User;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 用户表数据库操作Mapper
 *
 * @author coco8talk
 * @description 针对表【user(用户表)】的数据库操作Mapper
 * @createDate 2025-06-22 23:21:20
 * @Entity com.coco8talk.dawnward.user.model.entity.User
 */
@Mapper
public interface UserMapper extends BaseMapper<User> {
    
    int updateAvatarById(String avatarUrl, String avatarCosKey);

    /** 加行锁读取未删除用户，必须在事务内调用。 */
    @Select("SELECT * FROM user WHERE id = #{id} AND deleted = 0 FOR UPDATE")
    User selectByIdForUpdate(@Param("id") Long id);
}




