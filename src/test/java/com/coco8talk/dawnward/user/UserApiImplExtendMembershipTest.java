package com.coco8talk.dawnward.user;

import com.coco8talk.dawnward.auth.api.UserRoleEnums;
import com.coco8talk.dawnward.common.exception.BusinessException;
import com.coco8talk.dawnward.user.internal.UserApiImpl;
import com.coco8talk.dawnward.user.internal.persistence.User;
import com.coco8talk.dawnward.user.internal.persistence.UserMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.Period;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class UserApiImplExtendMembershipTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 6, 1, 12, 0, 0);

    private final UserMapper userMapper = mock(UserMapper.class);
    private final Clock clock = Clock.fixed(NOW.atZone(ZONE).toInstant(), ZONE);
    private final UserApiImpl api = new UserApiImpl(userMapper, clock);

    @Test
    void extendMembership_firstTime_countsFromNowAndKeepsRole() {
        user(UserRoleEnums.NORMAL, null);

        api.extendMembership(7L, Period.ofMonths(3));

        User saved = saved();
        assertThat(saved.getUserRole()).isNull();
        assertThat(saved.getVipExpireTime()).isEqualTo(NOW.plusMonths(3));
    }

    @Test
    void extendMembership_renewBeforeExpiry_stacksOnExistingExpiry() {
        LocalDateTime future = NOW.plusMonths(2);
        user(UserRoleEnums.ADMIN, future);

        api.extendMembership(7L, Period.ofMonths(1));

        User saved = saved();
        assertThat(saved.getUserRole()).isNull();
        assertThat(saved.getVipExpireTime()).isEqualTo(future.plusMonths(1));
    }

    @Test
    void extendMembership_afterExpiry_countsFromNow() {
        user(UserRoleEnums.BAN, NOW.minusDays(5));

        api.extendMembership(7L, Period.ofMonths(1));

        User saved = saved();
        assertThat(saved.getUserRole()).isNull();
        assertThat(saved.getVipExpireTime()).isEqualTo(NOW.plusMonths(1));
    }

    @Test
    void extendMembership_missingUser_throwsInsteadOfSilentlySkipping() {
        when(userMapper.selectByIdForUpdate(7L)).thenReturn(null);

        assertThatThrownBy(() -> api.extendMembership(7L, Period.ofMonths(1)))
            .isInstanceOf(BusinessException.class);
        verify(userMapper, never()).updateById(any(User.class));
    }

    private User user(UserRoleEnums role, LocalDateTime expire) {
        User u = new User();
        u.setId(7L);
        u.setUserRole(role.getCode());
        u.setVipExpireTime(expire);
        when(userMapper.selectByIdForUpdate(7L)).thenReturn(u);
        return u;
    }

    private User saved() {
        ArgumentCaptor<User> cap = ArgumentCaptor.forClass(User.class);
        verify(userMapper).updateById(cap.capture());
        return cap.getValue();
    }
}
