package com.lxq.auth.service;

import com.lxq.common.core.constant.SecurityConstants;
import com.lxq.common.core.context.SecurityContextHolder;
import com.lxq.common.core.event.UserProfileChangedEvent;
import com.lxq.common.security.service.TokenService;
import com.lxq.system.api.domain.SysUser;
import com.lxq.system.api.model.LoginUser;
import com.lxq.system.controller.SysProfileController;
import com.lxq.system.mapper.SysUserMapper;
import com.lxq.system.service.impl.SysUserServiceImpl;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ProfileRealtimeTest
{
    private final SysUserMapper userMapper = mock(SysUserMapper.class);
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);

    @AfterEach
    void clearSession()
    {
        SecurityContextHolder.remove();
    }

    @Test
    void publicProfileUpdateDoesNotWriteCachedAvatarOrOtherUnsubmittedFields()
    {
        LoginUser login = new LoginUser();
        login.setUserid(42L);
        SysUser cached = new SysUser(42L);
        cached.setNickName("旧昵称");
        cached.setAvatar("/statics/old.png");
        cached.setEmail("old@example.test");
        cached.setPassword("cached-password-hash");
        login.setSysUser(cached);
        SecurityContextHolder.set(SecurityConstants.LOGIN_USER, login);

        SysProfileController controller = new SysProfileController();
        ReflectionTestUtils.setField(controller, "userService", userService());
        ReflectionTestUtils.setField(controller, "tokenService", mock(TokenService.class));
        when(userMapper.updateUserProfile(any(SysUser.class))).thenReturn(1);
        SysUser request = new SysUser(99L);
        request.setNickName("新昵称");
        request.setAvatar("/statics/unsubmitted.png");

        assertTrue(controller.updateProfile(request).isSuccess());

        ArgumentCaptor<SysUser> fields = ArgumentCaptor.forClass(SysUser.class);
        verify(userMapper).updateUserProfile(fields.capture());
        assertEquals(42L, fields.getValue().getUserId());
        assertEquals("新昵称", fields.getValue().getNickName());
        assertNull(fields.getValue().getAvatar());
        assertNull(fields.getValue().getEmail());
        assertNull(fields.getValue().getPassword());
        verify(events).publishEvent(new UserProfileChangedEvent(42L));
    }

    @Test
    void successfulAvatarWritePublishesOnlyUserId()
    {
        when(userMapper.updateUserAvatar(42L, "/statics/current.png")).thenReturn(1);

        assertTrue(userService().updateUserAvatar(42L, "/statics/current.png"));

        verify(events).publishEvent(new UserProfileChangedEvent(42L));
    }

    @Test
    void missingAvatarWriteDoesNotPublish()
    {
        assertFalse(userService().updateUserAvatar(42L, "/statics/current.png"));

        verifyNoInteractions(events);
    }

    private SysUserServiceImpl userService()
    {
        SysUserServiceImpl users = new SysUserServiceImpl();
        ReflectionTestUtils.setField(users, "userMapper", userMapper);
        ReflectionTestUtils.setField(users, "eventPublisher", events);
        return users;
    }
}
