package com.lxq.system.controller;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.lxq.common.core.exception.ServiceException;
import com.lxq.common.core.web.domain.AjaxResult;
import com.lxq.common.log.annotation.Log;
import com.lxq.common.log.enums.BusinessType;
import com.lxq.common.security.annotation.RequiresPermissions;
import com.lxq.common.security.utils.SecurityUtils;
import com.lxq.system.api.domain.SysUser;
import com.lxq.system.service.ISysUserService;
import com.lxq.system.service.ISysUserWechatService;
import com.lxq.system.service.impl.SysUserBindingService;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Date;
import java.util.List;
import java.util.Objects;

/** 用户管理中的登录方式。只返回状态和脱敏后的第三方标识。 */
@RestController
@RequestMapping("/user/{userId}/bindings")
public class SysUserBindingController
{
    private final ISysUserService userService;
    private final SysUserBindingService bindings;
    private final ISysUserWechatService wechat;

    public SysUserBindingController(ISysUserService userService, SysUserBindingService bindings,
            ISysUserWechatService wechat)
    {
        this.userService = userService;
        this.bindings = bindings;
        this.wechat = wechat;
    }

    @RequiresPermissions("system:user:query")
    @GetMapping
    public AjaxResult bindings(@PathVariable Long userId)
    {
        SysUser user = checkedUser(userId);
        var social = bindings.listSocial(userId).stream()
                .map(row -> new Social(row.provider(), mask(row.subject()), row.createdAt())).toList();
        var accounts = wechat.listActiveByUserId(userId).stream()
                .map(row -> new Wechat(row.getId(), row.getPlatform(), row.getNickname(),
                        mask(row.getOpenid() == null || row.getOpenid().isBlank() ? row.getUnionid() : row.getOpenid()),
                        row.getBindTime())).toList();
        return AjaxResult.success(new Methods(SecurityUtils.hasUsablePassword(user.getPassword()),
                Objects.toString(user.getEmail(), ""), "1".equals(user.getEmailVerified()),
                Objects.toString(user.getPhonenumber(), ""), social, accounts));
    }

    @RequiresPermissions("system:user:edit")
    @Log(title = "用户管理", businessType = BusinessType.UPDATE)
    @DeleteMapping("/social/{provider}")
    public AjaxResult unlinkSocial(@PathVariable Long userId, @PathVariable String provider)
    {
        userService.checkUserAllowed(checkedUser(userId));
        bindings.unlinkSocial(userId, provider);
        return AjaxResult.success(true);
    }

    @RequiresPermissions("system:user:edit")
    @Log(title = "用户管理", businessType = BusinessType.UPDATE)
    @DeleteMapping("/wechat/{bindId}")
    public AjaxResult unlinkWechat(@PathVariable Long userId, @PathVariable Long bindId)
    {
        userService.checkUserAllowed(checkedUser(userId));
        wechat.unbindWithCheck(userId, bindId);
        return AjaxResult.success(true);
    }

    private SysUser checkedUser(Long userId)
    {
        userService.checkUserDataScope(userId);
        SysUser user = userService.selectUserById(userId);
        if (user == null || !"0".equals(user.getDelFlag()))
        {
            throw new ServiceException("用户不存在或已删除");
        }
        return user;
    }

    private static String mask(String value)
    {
        return value == null || value.length() <= 4 ? "***" : "***" + value.substring(value.length() - 4);
    }

    public record Methods(boolean hasPassword, String email, boolean emailVerified, String phonenumber,
            List<Social> social, List<Wechat> wechat) {}

    public record Social(String provider, String maskedSubject,
            @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") Date boundAt) {}

    public record Wechat(Long id, String platform, String nickname, String maskedOpenid,
            @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") Date bindTime) {}
}
