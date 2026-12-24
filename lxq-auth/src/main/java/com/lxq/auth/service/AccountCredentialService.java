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
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AccountCredentialService
{
    private final SocialAccountService accounts;
    private final RemoteUserService users;
    private final SysLoginService login;
    private final SysPasswordService passwords;
    private final SocialLoginService social;

    public AccountCredentialService(SocialAccountService accounts, RemoteUserService users,
            SysLoginService login, SysPasswordService passwords, SocialLoginService social)
    {
        this.accounts = accounts;
        this.users = users;
        this.login = login;
        this.passwords = passwords;
        this.social = social;
    }

    @Transactional(rollbackFor = Exception.class)
    public void setPassword(LoginUser session, SetPasswordBody body)
    {
        login.validateStrongPassword(body.getPassword());
        if (!body.getPassword().equals(body.getConfirmPassword()))
        {
            throw new ServiceException("两次输入的密码不一致");
        }

        SysUser current = requireActiveUser(session.getUserid());
        if (current.getPassword() != null && !current.getPassword().isEmpty())
        {
            throw new ServiceException("当前账号已设置密码，请使用修改密码功能");
        }
        if (!"1".equals(current.getEmailVerified()) || current.getEmail() == null || current.getEmail().isBlank())
        {
            throw new ServiceException("请先绑定并验证邮箱，再设置登录密码");
        }

        String encoded = SecurityUtils.encryptPassword(body.getPassword());
        requireSuccess(users.setPassword(session.getUserid(), encoded, SecurityConstants.INNER), "设置密码失败，请重试");
    }

    @Transactional(rollbackFor = Exception.class)
    public void removePassword(Long userId, String password)
    {
        // 与绑定和解绑第三方账号 共用同一用户行锁，任何顺序都必须保留可用的登录方式。
        SysUser current = requireActiveUser(userId);
        if (!SecurityUtils.hasUsablePassword(current.getPassword()))
        {
            throw new ServiceException("当前账号没有可移除的登录密码");
        }
        if (!social.hasAnyActiveProvider(userId))
        {
            throw new ServiceException("请先绑定可用的第三方登录，再移除密码");
        }
        if (password == null || password.isBlank())
        {
            throw new ServiceException("请输入当前密码");
        }
        passwords.validate(current, password);
        requireSuccess(users.removePassword(userId, current.getPassword(), SecurityConstants.INNER),
                "当前密码已变更，请重新登录后重试");
    }

    private SysUser requireActiveUser(Long userId)
    {
        SysUser current = accounts.lockUser(userId);
        if (current == null || !"0".equals(current.getStatus()) || !"0".equals(current.getDelFlag()))
        {
            throw new ServiceException("当前账号不可用");
        }
        return current;
    }

    private static void requireSuccess(R<Boolean> result, String message)
    {
        if (result == null || R.isError(result) || !Boolean.TRUE.equals(result.getData()))
        {
            throw new ServiceException(result != null && R.isError(result) ? result.getMsg() : message);
        }
    }
}
