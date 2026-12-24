package com.lxq.auth.service;

import com.lxq.auth.form.SetPasswordBody;
import com.lxq.auth.social.SocialLoginService;
import com.lxq.common.core.constant.SecurityConstants;
import com.lxq.common.core.domain.R;
import com.lxq.common.core.exception.ServiceException;
import com.lxq.common.security.utils.SecurityUtils;
import com.lxq.system.api.RemoteUserService;
import com.lxq.system.api.SocialAccountService;
import com.lxq.system.api.domain.SysUser;
import com.lxq.system.api.model.LoginUser;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AccountCredentialServiceTest
{
    private static final long USER = 42L;
    private static final String PASSWORD = "NewPass123";
    private final SocialAccountService accounts = mock(SocialAccountService.class);
    private final RemoteUserService users = mock(RemoteUserService.class);
    private final SocialLoginService social = mock(SocialLoginService.class);
    private final AccountCredentialService service = new AccountCredentialService(accounts, users,
            new SysLoginService(), mock(SysPasswordService.class), social);

    @Test
    void setupRequiresAVerifiedAddressOnTheStoredAccount()
    {
        LoginUser session = new LoginUser();
        session.setUserid(USER);
        session.setSysUser(user("1", "previous@example.test"));

        when(accounts.lockUser(USER)).thenReturn(user("0", "current@example.test"), user("1", ""));
        assertTrue(assertThrows(ServiceException.class, () -> service.setPassword(session, password()))
                .getMessage().contains("绑定并验证邮箱"));
        assertThrows(ServiceException.class, () -> service.setPassword(session, password()));
        verifyNoInteractions(users, social);
    }

    @Test
    void verifiedAddressAllowsSetupWithOnlyThePasswordAndConfirmation()
    {
        LoginUser session = new LoginUser();
        session.setUserid(USER);
        when(accounts.lockUser(USER)).thenReturn(user("1", "current@example.test"));
        when(users.setPassword(eq(USER), anyString(), eq(SecurityConstants.INNER))).thenReturn(R.ok(true));

        service.setPassword(session, password());

        ArgumentCaptor<String> bcrypt = ArgumentCaptor.forClass(String.class);
        verify(users).setPassword(eq(USER), bcrypt.capture(), eq(SecurityConstants.INNER));
        assertTrue(SecurityUtils.matchesPassword(PASSWORD, bcrypt.getValue()));
        verifyNoInteractions(social);
    }

    @Test
    void removingPasswordRequiresAnActiveProviderUnderTheUserLock()
    {
        SysUser account = user("1", "verified@example.test");
        account.setPassword(SecurityUtils.encryptPassword(PASSWORD));
        when(accounts.lockUser(USER)).thenReturn(account);
        when(social.hasAnyActiveProvider(USER)).thenReturn(false, true);
        assertThrows(ServiceException.class, () -> service.removePassword(USER, PASSWORD));
        verifyNoInteractions(users);
        when(users.removePassword(USER, account.getPassword(), SecurityConstants.INNER)).thenReturn(R.ok(true));
        service.removePassword(USER, PASSWORD);
        verify(users).removePassword(USER, account.getPassword(), SecurityConstants.INNER);
    }

    private static SysUser user(String verified, String email)
    {
        SysUser user = new SysUser(USER);
        user.setStatus("0");
        user.setDelFlag("0");
        user.setEmailVerified(verified);
        user.setEmail(email);
        return user;
    }

    private static SetPasswordBody password()
    {
        SetPasswordBody body = new SetPasswordBody();
        body.setPassword(PASSWORD);
        body.setConfirmPassword(PASSWORD);
        return body;
    }
}
