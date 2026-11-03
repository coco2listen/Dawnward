package com.coco8talk.dawnward.user.provider;

import com.coco8talk.dawnward.auth.api.MembershipAuthorizer;
import com.coco8talk.dawnward.auth.api.UserRoleEnums;
import com.coco8talk.dawnward.user.model.entity.User;
import com.coco8talk.dawnward.user.mapper.UserMapper;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDateTime;

/** {@link MembershipAuthorizer} 的实现：每次按 id 读用户表，当前时间取自注入的 {@link Clock}。 */
@Component
public class MembershipAuthorizerProvider implements MembershipAuthorizer {

    private final UserMapper userMapper;
    private final Clock clock;

    public MembershipAuthorizerProvider(UserMapper userMapper, Clock clock) {
        this.userMapper = userMapper;
        this.clock = clock;
    }

    @Override
    public boolean canViewMemberOnlyAnswers(Long userId) {
        User user = findUser(userId);
        if (user == null) {
            return false;
        }
        if (UserRoleEnums.ADMIN.getCode().equals(user.getUserRole())) {
            return true;
        }
        return isActive(user);
    }

    @Override
    public boolean isActiveMember(Long userId) {
        User user = findUser(userId);
        return user != null && isActive(user);
    }

    private User findUser(Long userId) {
        return userId == null ? null : userMapper.selectById(userId);
    }

    private boolean isActive(User user) {
        if (UserRoleEnums.BAN.getCode().equals(user.getUserRole())) {
            return false;
        }
        LocalDateTime expireTime = user.getVipExpireTime();
        return expireTime != null && expireTime.isAfter(LocalDateTime.now(clock));
    }
}
