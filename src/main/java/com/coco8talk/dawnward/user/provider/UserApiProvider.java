package com.coco8talk.dawnward.user.provider;

import cn.hutool.core.collection.CollUtil;
import com.coco8talk.dawnward.user.api.UserApi;
import com.coco8talk.dawnward.user.api.UserView;
import com.coco8talk.dawnward.user.model.entity.User;
import com.coco8talk.dawnward.user.mapper.UserMapper;
import com.coco8talk.dawnward.common.exception.BusinessException;
import com.coco8talk.dawnward.common.exception.ErrorCode;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.Period;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/** {@link UserApi} 的内部实现，直接读取用户持久层。 */
@Component
public class UserApiProvider implements UserApi {

    private final UserMapper userMapper;
    private final Clock clock;

    public UserApiProvider(UserMapper userMapper, Clock clock) {
        this.userMapper = userMapper;
        this.clock = clock;
    }

    @Override
    public List<UserView> getByIds(Collection<Long> userIds) {
        if (CollUtil.isEmpty(userIds)) {
            return Collections.emptyList();
        }
        return userMapper.selectByIds(userIds).stream()
                .filter(Objects::nonNull)
                .map(UserApiProvider::toView)
                .toList();
    }

    @Override
    public UserView getById(Long userId) {
        if (userId == null) {
            return null;
        }
        User user = userMapper.selectById(userId);
        return user == null ? null : toView(user);
    }

    @Override
    public void updateAvatar(Long userId, String avatarUrl) {
        userMapper.updateAvatarById(avatarUrl, String.valueOf(userId), LocalDateTime.now(clock));
    }

    /** 加入调用方事务并对用户行加锁，使同一用户的并发续期串行累计；仅保证数据库事务内原子。 */
    @Override
    @Transactional
    public void extendMembership(Long userId, Period period) {
        if (userId == null || period == null) {
            return;
        }
        User user = userMapper.selectByIdForUpdate(userId);
        if (user == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND.getCode(), "用户不存在，无法延长会员");
        }
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDateTime base = (user.getVipExpireTime() != null && user.getVipExpireTime().isAfter(now))
                ? user.getVipExpireTime() : now;
        User update = new User();
        update.setId(userId);
        update.setVipExpireTime(base.plus(period));
        userMapper.updateById(update);
    }

    private static UserView toView(User user) {
        return new UserView(
                user.getId(),
                user.getUserName(),
                user.getUserAvatar(),
                user.getUserRole(),
                user.getUserProfile(),
                user.getCreateTime());
    }
}
