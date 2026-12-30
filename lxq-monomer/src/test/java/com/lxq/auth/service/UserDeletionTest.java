package com.lxq.auth.service;

import com.lxq.system.mapper.SysUserMapper;
import com.lxq.system.mapper.SysUserPostMapper;
import com.lxq.system.mapper.SysUserRoleMapper;
import com.lxq.system.mapper.SysUserSocialMapper;
import com.lxq.system.service.impl.SysUserServiceImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class UserDeletionTest
{
    @Mock SysUserMapper users;
    @Mock SysUserRoleMapper roles;
    @Mock SysUserPostMapper posts;
    @Mock SysUserSocialMapper bindings;
    @Mock ApplicationEventPublisher events;
    @Spy @InjectMocks SysUserServiceImpl service;

    @Test
    void singleDeletionLocksUserBeforeReleasingIdentities()
    {
        when(users.deleteUserById(42L)).thenReturn(1);
        assertEquals(1, service.deleteUserById(42L));
        var order = inOrder(users, bindings);
        order.verify(users).deleteUserById(42L);
        order.verify(bindings).deleteForDeletedUsers(42L);
    }

    @Test
    void batchDeletionReleasesOnlyRequestedUsersAfterSoftDelete()
    {
        Long[] ids = {42L, 43L};
        doNothing().when(service).checkUserDataScope(anyLong());
        when(users.deleteUserByIds(ids)).thenReturn(2);
        assertEquals(2, service.deleteUserByIds(ids));
        var order = inOrder(users, bindings);
        order.verify(users).deleteUserByIds(ids);
        order.verify(bindings).deleteForDeletedUsers(ids);
    }
}
