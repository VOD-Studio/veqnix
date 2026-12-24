package com.lxq.system.service.impl;

import com.lxq.common.core.exception.ServiceException;
import com.lxq.common.security.utils.SecurityUtils;
import com.lxq.system.api.domain.SysUser;
import com.lxq.system.mapper.SysUserSocialMapper;
import com.lxq.system.mapper.SysUserWechatMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/** 第三方登录和微信解绑共用用户行锁，避免并发操作移除最后一种登录方式。 */
@Service
public class SysUserBindingService
{
    private final SysUserSocialMapper social;
    private final SysUserWechatMapper wechat;

    public SysUserBindingService(SysUserSocialMapper social, SysUserWechatMapper wechat)
    {
        this.social = social;
        this.wechat = wechat;
    }

    public List<SysUserSocialMapper.Binding> listSocial(Long userId)
    {
        var rows = social.listByUserId(userId);
        var result = new java.util.ArrayList<SysUserSocialMapper.Binding>();
        boolean hasQq = false;
        for (var row : rows)
        {
            if ("qqandroid".equals(row.provider()) || "qq".equals(row.provider()))
            {
                if (!hasQq) result.add(new SysUserSocialMapper.Binding("qq", row.subject(), row.createdAt()));
                hasQq = true;
            }
            else result.add(row);
        }
        return result;
    }

    @Transactional(rollbackFor = Exception.class)
    public void unlinkSocial(Long userId, String provider)
    {
        if (provider == null || !provider.matches("[a-z0-9-]{1,32}"))
        {
            throw new ServiceException("登录方式无效");
        }
        SysUser user = lockUser(userId);
        var rows = listSocial(userId);
        if (rows.stream().noneMatch(row -> provider.equals(row.provider())))
        {
            throw new ServiceException("该用户未绑定该登录方式");
        }
        boolean otherSocial = rows.stream().anyMatch(row -> !provider.equals(row.provider()));
        requireRemainingMethod(user, otherSocial, null);
        int removed = "qq".equals(provider) ? social.deleteQq(userId) : social.deleteProvider(userId, provider);
        if (removed == 0)
        {
            throw new ServiceException("该用户未绑定该登录方式");
        }
    }

    SysUser lockUser(Long userId)
    {
        SysUser user = social.lockUser(userId);
        if (user == null || !"0".equals(user.getDelFlag()))
        {
            throw new ServiceException("用户不存在或已删除");
        }
        return user;
    }

    void requireRemainingMethod(SysUser user, boolean otherSocial, Long excludedWechatId)
    {
        if (SecurityUtils.hasUsablePassword(user.getPassword()) || "1".equals(user.getEmailVerified()) || otherSocial)
        {
            return;
        }
        boolean hasOtherWechat = wechat.selectActiveByUserId(user.getUserId()).stream()
                .anyMatch(w -> !w.getId().equals(excludedWechatId));
        if (!hasOtherWechat)
        {
            throw new ServiceException("解绑后将没有任何可用的登录方式，请先为该用户设置密码或绑定其他登录方式");
        }
    }
}
