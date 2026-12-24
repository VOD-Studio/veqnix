package com.lxq.auth.service;

import com.lxq.auth.controller.TokenController;
import com.lxq.auth.form.LoginBody;
import com.lxq.common.core.constant.Constants;
import com.lxq.common.core.constant.SecurityConstants;
import com.lxq.common.core.domain.R;
import com.lxq.common.core.exception.ServiceException;
import com.lxq.common.redis.service.RedisService;
import com.lxq.common.security.service.TokenService;
import com.lxq.system.api.RemoteUserService;
import com.lxq.system.api.domain.SysUser;
import com.lxq.system.api.model.LoginUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PhoneSignInTest
{
    private static final String PHONE = "13800138000";
    private static final String NAME = "phone-fixture";
    private static final String PASSWORD = "Example123";
    private final RemoteUserService users = mock(RemoteUserService.class);
    private final SysPasswordService passwords = mock(SysPasswordService.class);
    private final SysRecordLogService audit = mock(SysRecordLogService.class);
    private final TokenService tokens = mock(TokenService.class);
    private final SysLoginService login = new SysLoginService();
    private final TokenController controller = new TokenController();

    @BeforeEach
    void attachLoginDependencies()
    {
        ReflectionTestUtils.setField(login, "remoteUserService", users);
        ReflectionTestUtils.setField(login, "passwordService", passwords);
        ReflectionTestUtils.setField(login, "recordLogService", audit);
        ReflectionTestUtils.setField(login, "redisService", mock(RedisService.class));

        ReflectionTestUtils.setField(controller, "sysLoginService", login);
        ReflectionTestUtils.setField(controller, "remoteUserService", users);
        ReflectionTestUtils.setField(controller, "tokenService", tokens);
    }

    @Test
    void phoneAndAccountNameUseTheSamePasswordAccountAndAuditName()
    {
        LoginUser account = account(42L, NAME);
        when(users.getUserInfoByUsernameOrPhone(PHONE, SecurityConstants.INNER)).thenReturn(R.ok(account));
        when(users.getUserInfo(NAME, SecurityConstants.INNER)).thenReturn(R.ok(account));

        assertSame(account, login.login(PHONE, PASSWORD));
        assertSame(account, login.login(NAME, PASSWORD));

        verify(passwords, times(2)).validate(account.getSysUser(), PASSWORD);
        verify(audit, times(2)).recordLogininfor(NAME, Constants.LOGIN_SUCCESS, "登录成功");
        verify(users, never()).getUserInfo(PHONE, SecurityConstants.INNER);
    }

    @Test
    void missingOrAmbiguousIdentifierDoesNotAttemptPasswordValidation()
    {
        when(users.getUserInfoByUsernameOrPhone(PHONE, SecurityConstants.INNER)).thenReturn(R.fail());

        ServiceException error = assertThrows(ServiceException.class, () -> login.login(PHONE, PASSWORD));

        assertEquals("用户名或密码错误", error.getMessage());
        verifyNoInteractions(passwords);
        verify(users, never()).recordUserLogin(any(SysUser.class), any());
    }

    @Test
    void phoneSignInKeepsTheTokenWhenTheSameAccountStillOwnsTheIdentifier()
    {
        LoginUser account = account(42L, NAME);
        when(users.getUserInfoByUsernameOrPhone(PHONE, SecurityConstants.INNER)).thenReturn(R.ok(account));
        when(tokens.createToken(account)).thenReturn(Map.of("access_token", "issued-token"));

        assertTrue(R.isSuccess(controller.login(phoneForm())));
        verify(tokens, never()).delLoginUser("issued-token");
        verify(users, times(2)).getUserInfoByUsernameOrPhone(PHONE, SecurityConstants.INNER);
    }

    @Test
    void phoneSignInRevokesTheTokenWhenTheIdentifierChangesOwner()
    {
        LoginUser verified = account(42L, NAME);
        LoginUser replacement = account(84L, PHONE);
        when(users.getUserInfoByUsernameOrPhone(PHONE, SecurityConstants.INNER))
                .thenReturn(R.ok(verified), R.ok(replacement));
        when(tokens.createToken(verified)).thenReturn(Map.of("access_token", "issued-token"));

        assertTrue(R.isError(controller.login(phoneForm())));
        verify(tokens).delLoginUser("issued-token");
    }

    private static LoginBody phoneForm()
    {
        LoginBody body = new LoginBody();
        body.setUsername(PHONE);
        body.setPassword(PASSWORD);
        return body;
    }

    private static LoginUser account(Long id, String username)
    {
        SysUser user = new SysUser(id);
        user.setUserName(username);
        user.setPhonenumber(PHONE);
        user.setStatus("0");
        user.setDelFlag("0");
        user.setPassword("test-password-hash");
        LoginUser account = new LoginUser();
        account.setSysUser(user);
        return account;
    }
}
