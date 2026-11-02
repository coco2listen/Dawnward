package com.coco8talk.dawnward.user.internal;

import com.coco8talk.dawnward.auth.MembershipAuthorizer;
import com.coco8talk.dawnward.auth.UserRoleEnums;
import com.coco8talk.dawnward.user.internal.persistence.User;
import com.coco8talk.dawnward.user.internal.persistence.UserMapper;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDateTime;

/** {@link MembershipAuthorizer} 的实现：每次按 id 读用户表，当前时间取自注入的 {@link Clock}。 */
@Component
public class MembershipAuthorizerImpl implements MembershipAuthorizer {

    private final UserMapper userMapper;
    private final Clock clock;

    public MembershipAuthorizerImpl(UserMapper userMapper, Clock clock) {
        this.userMapper = userMapper;
        this.clock = clock;
    }

    @Override
    public boolean canViewMemberOnlyAnswers(Long userId) {
        if (userId == null) {
            return false;
        }
        User user = userMapper.selectById(userId);
        if (user == null) {
            return false;
        }
        Integer role = user.getUserRole();
        if (UserRoleEnums.ADMIN.getCode().equals(role)) {
            return true;
        }
        if (UserRoleEnums.BAN.getCode().equals(role)) {
            return false;
        }
        LocalDateTime expireTime = user.getVipExpireTime();
        return expireTime != null && expireTime.isAfter(LocalDateTime.now(clock));
    }
}
