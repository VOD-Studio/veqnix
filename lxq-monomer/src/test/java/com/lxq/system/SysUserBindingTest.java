package com.lxq.system;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.common.core.exception.ServiceException;
import com.lxq.common.security.utils.SecurityUtils;
import com.lxq.system.api.domain.SysUser;
import com.lxq.system.api.domain.SysUserWechat;
import com.lxq.system.controller.SysUserBindingController;
import com.lxq.system.mapper.SysUserSocialMapper;
import com.lxq.system.mapper.SysUserWechatMapper;
import com.lxq.system.service.ISysUserService;
import com.lxq.system.service.ISysUserWechatService;
import com.lxq.system.service.impl.SysUserBindingService;
import com.lxq.system.service.impl.SysUserWechatServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SysUserBindingTest
{
    private final ISysUserService users = mock(ISysUserService.class);
    private final ISysUserWechatService wechat = mock(ISysUserWechatService.class);
    private final SysUserSocialMapper social = mock(SysUserSocialMapper.class);
    private final SysUserWechatMapper mapper = mock(SysUserWechatMapper.class);
    private final SysUserBindingService bindings = new SysUserBindingService(social, mapper);
    private final SysUserBindingController controller = new SysUserBindingController(users, bindings, wechat);
    private final SysUser user = new SysUser(42L);
    private final SysUserWechat wx = new SysUserWechat();
    private final SysUserSocialMapper.Binding google = new SysUserSocialMapper.Binding("google", "private-1234", new Date());

    @BeforeEach
    void setUp()
    {
        user.setDelFlag("0");
        when(users.selectUserById(42L)).thenReturn(user);
        when(social.lockUser(42L)).thenReturn(user);
        when(social.listByUserId(42L)).thenReturn(List.of(google));
        wx.setId(7L);
        wx.setStatus("0");
        wx.setPlatform("OA");
        wx.setUserId(42L);
        wx.setOpenid("private-5678");
        wx.setUnionid("private-union");
        wx.setBindTime(new Date());
    }

    @Test
    void listsOnlyMaskedIdentifiersAndCredentialStatus() throws Exception
    {
        user.setPassword(SecurityUtils.encryptPassword("Valid-1234"));
        user.setEmailVerified("1");
        user.setEmail("test@example.org");
        when(wechat.listActiveByUserId(42L)).thenReturn(List.of(wx));
        when(social.listByUserId(42L)).thenReturn(List.of(google, new SysUserSocialMapper.Binding("qq", "abcd", new Date())));
        var data = new ObjectMapper().valueToTree(controller.bindings(42L).get("data"));
        verify(users).checkUserDataScope(42L);
        assertTrue(data.path("hasPassword").asBoolean());
        assertTrue(data.path("emailVerified").asBoolean());
        assertEquals("", data.get("phonenumber").asText());
        assertEquals("***1234", data.at("/social/0/maskedSubject").asText());
        assertEquals("***", data.at("/social/1/maskedSubject").asText());
        assertEquals("***5678", data.at("/wechat/0/maskedOpenid").asText());
        assertEquals(19, data.at("/wechat/0/bindTime").asText().length());
        assertEquals(19, data.at("/social/0/boundAt").asText().length());
        for (String sensitive : List.of("private-", "abcd", user.getPassword(), "clientId"))
        {
            assertFalse(data.toString().contains(sensitive));
        }
    }

    @Test
    void rejectsInvalidUnknownAndLastMethodEvenWithMultipleClients()
    {
        assertThrows(ServiceException.class, () -> controller.unlinkSocial(42L, "bad!"));
        assertThrows(ServiceException.class, () -> controller.bindings(17L));
        assertThrows(ServiceException.class, () -> controller.unlinkSocial(42L, "qq"));
        user.setPassword("unusable");
        when(social.listByUserId(42L)).thenReturn(List.of(google, google));
        assertTrue(assertThrows(ServiceException.class, () -> controller.unlinkSocial(42L, "google"))
                .getMessage().contains("没有任何可用的登录方式"));
        verify(social, never()).deleteProvider(anyLong(), anyString());
    }

    @Test
    void legacyQqBindingsCannotCountAsSeparateRecoveryMethods()
    {
        when(social.listByUserId(42L)).thenReturn(List.of(
                new SysUserSocialMapper.Binding("qqandroid", "mobile", new Date()),
                new SysUserSocialMapper.Binding("qq", "web", new Date())));
        assertEquals(1, bindings.listSocial(42L).size());
        assertThrows(ServiceException.class, () -> controller.unlinkSocial(42L, "qq"));
        verify(social, never()).deleteQq(anyLong());
    }

    @Test
    void scopedAdminCanUnlinkWithoutKnowingPassword()
    {
        when(mapper.selectActiveByUserId(42L)).thenReturn(List.of(wx));
        when(social.deleteProvider(42L, "google")).thenReturn(2);
        assertEquals(true, controller.unlinkSocial(42L, "google").get("data"));
        verify(social).lockUser(42L);
        verify(social).deleteProvider(42L, "google");
        controller.unlinkWechat(42L, 7L);
        verify(wechat).unbindWithCheck(42L, 7L);
        verify(users, times(2)).checkUserDataScope(42L);
        verify(users, times(2)).checkUserAllowed(user);
    }

    @Test
    void wechatOnlyAccountNeedsAnotherMethodAndSocialCounts()
    {
        var service = new SysUserWechatServiceImpl();
        ReflectionTestUtils.setField(service, "bindings", bindings);
        ReflectionTestUtils.setField(service, "wechatMapper", mapper);
        when(mapper.selectById(7L)).thenReturn(wx);
        when(mapper.selectActiveByUserId(42L)).thenReturn(List.of(wx));
        when(mapper.unbindById(7L)).thenReturn(1);
        when(social.listByUserId(42L)).thenReturn(List.of());
        assertThrows(ServiceException.class, () -> service.unbindWithCheck(42L, 7L));
        verify(mapper, never()).unbindById(7L);
        when(social.listByUserId(42L)).thenReturn(List.of(google));
        service.unbindWithCheck(42L, 7L);
        verify(mapper).unbindById(7L);
    }
}
