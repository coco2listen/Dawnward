package com.coco8talk.dawnward.user;

import com.coco8talk.dawnward.user.internal.UserApiImpl;
import com.coco8talk.dawnward.user.internal.persistence.User;
import com.coco8talk.dawnward.user.internal.persistence.UserMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDateTime;
import java.time.Period;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class UserApiImplGrantVipTest {

    private final UserMapper userMapper = mock(UserMapper.class);
    private final UserApiImpl api = new UserApiImpl(userMapper);

    @Test
    void grantVip_firstTime_setsRoleVipAndExpiryFromNow() {
        User u = new User();
        u.setId(7L);
        u.setUserRole(1);
        u.setVipExpireTime(null);
        when(userMapper.selectById(7L)).thenReturn(u);

        api.grantVip(7L, Period.ofMonths(3));

        ArgumentCaptor<User> cap = ArgumentCaptor.forClass(User.class);
        verify(userMapper).updateById(cap.capture());
        User saved = cap.getValue();
        assertThat(saved.getUserRole()).isEqualTo(2);
        assertThat(saved.getVipExpireTime()).isAfter(LocalDateTime.now().plusMonths(3).minusMinutes(1));
    }

    @Test
    void grantVip_renewBeforeExpiry_stacksOnExistingExpiry() {
        LocalDateTime future = LocalDateTime.now().plusMonths(2);
        User u = new User();
        u.setId(7L);
        u.setUserRole(2);
        u.setVipExpireTime(future);
        when(userMapper.selectById(7L)).thenReturn(u);

        api.grantVip(7L, Period.ofMonths(1));

        ArgumentCaptor<User> cap = ArgumentCaptor.forClass(User.class);
        verify(userMapper).updateById(cap.capture());
        assertThat(cap.getValue().getVipExpireTime())
            .isAfter(future.plusMonths(1).minusMinutes(1));
    }
}
