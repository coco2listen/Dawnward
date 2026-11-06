package com.coco8talk.dawnward.user.service.impl;

import com.coco8talk.dawnward.auth.api.AuthSessionApi;
import com.coco8talk.dawnward.auth.api.MembershipAuthorizer;
import com.coco8talk.dawnward.auth.api.SessionUserDTO;
import com.coco8talk.dawnward.common.response.ApiResponse;
import com.coco8talk.dawnward.user.model.entity.User;
import com.coco8talk.dawnward.user.mapper.UserMapper;
import com.coco8talk.dawnward.user.service.impl.UserServiceImpl;
import com.coco8talk.dawnward.user.model.vo.LoginUserVO;
import org.junit.jupiter.api.Test;
import org.redisson.api.RedissonClient;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class UserServiceTest {

    private final UserMapper userMapper = mock(UserMapper.class);
    private final AuthSessionApi authSessionApi = mock(AuthSessionApi.class);
    private final RedissonClient redisson = mock(RedissonClient.class);
    private final MembershipAuthorizer membershipAuthorizer = mock(MembershipAuthorizer.class);
    private final UserServiceImpl service =
            new UserServiceImpl(redisson, authSessionApi, List.of(), membershipAuthorizer);

    @Test
    void getCurrentLoginUser_returnsLoginVoForSession() {
        SessionUserDTO session = new SessionUserDTO();
        session.setId(9L);
        when(authSessionApi.currentSession()).thenReturn(session);

        User u = new User();
        u.setId(9L);
        u.setUserAccount("alice");
        u.setUserRole(1);
        when(userMapper.selectById(9L)).thenReturn(u);

        ReflectionTestUtils.setField(service, "baseMapper", userMapper);

        ApiResponse<LoginUserVO> result = service.getCurrentLoginUser();

        assertThat(result.getData().getUserAccount()).isEqualTo("alice");
        assertThat(result.getData().getUserRole()).isEqualTo(1);
    }
}
