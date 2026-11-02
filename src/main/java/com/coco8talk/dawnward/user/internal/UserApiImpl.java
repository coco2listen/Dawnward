package com.coco8talk.dawnward.user.internal;

import com.coco8talk.dawnward.user.UserApi;
import com.coco8talk.dawnward.user.UserView;
import com.coco8talk.dawnward.user.internal.persistence.User;
import com.coco8talk.dawnward.user.internal.persistence.UserMapper;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.Period;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/** {@link UserApi} 的内部实现，直接读取用户持久层。 */
@Component
public class UserApiImpl implements UserApi {

    private final UserMapper userMapper;
    private final Clock clock;

    public UserApiImpl(UserMapper userMapper, Clock clock) {
        this.userMapper = userMapper;
        this.clock = clock;
    }

    @Override
    public List<UserView> getByIds(Collection<Long> userIds) {
        if (userIds == null || userIds.isEmpty()) {
            return Collections.emptyList();
        }
        return userMapper.selectBatchIds(userIds).stream()
                .filter(Objects::nonNull)
                .map(UserApiImpl::toView)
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
        userMapper.updateAvatarById(avatarUrl, String.valueOf(userId));
    }

    @Override
    public void extendMembership(Long userId, Period period) {
        if (userId == null || period == null) {
            return;
        }
        User user = userMapper.selectById(userId);
        if (user == null) {
            return;
        }
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDateTime base = (user.getVipExpireTime() != null && user.getVipExpireTime().isAfter(now))
                ? user.getVipExpireTime() : now;
        user.setVipExpireTime(base.plus(period));
        userMapper.updateById(user);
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
