package com.lxq.system.controller;

import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import com.lxq.common.core.domain.R;
import com.lxq.common.security.annotation.InnerAuth;
import com.lxq.system.api.domain.SysUser;
import com.lxq.system.api.domain.SysUserWechat;
import com.lxq.system.service.ISysUserWechatService;

/**
 * 用户微信绑定（仅内部调用，认证中心经 LocalRemoteUserService 直调）
 *
 * @author lxq
 */
@RestController
@RequestMapping("/user/wechat")
public class SysUserWechatController
{
    @Autowired
    private ISysUserWechatService wechatService;

    /** 按微信身份查活跃绑定：unionid 优先全局定位，降级 platform+appid+openid。 */
    @InnerAuth
    @PostMapping("/find-active")
    public R<SysUserWechat> findActive(@RequestBody SysUserWechat probe)
    {
        return R.ok(wechatService.findActiveBinding(probe));
    }

    /** 查用户当前活跃微信绑定列表。 */
    @InnerAuth
    @GetMapping("/binding/{userId}")
    public R<List<SysUserWechat>> binding(@PathVariable("userId") Long userId)
    {
        return R.ok(wechatService.listActiveByUserId(userId));
    }

    /** 已有账号绑定微信（同平台重复绑定/微信已被他人绑定时失败）。 */
    @InnerAuth
    @PutMapping("/bind")
    public R<Boolean> bind(@RequestParam("userId") Long userId,
                           @RequestBody SysUserWechat wechat)
    {
        wechatService.bindWechat(userId, wechat);
        return R.ok(Boolean.TRUE);
    }

    /** 微信新用户建号并绑定（同事务：占用校验→建号→默认角色→邮箱已验证→绑定）。 */
    @InnerAuth
    @PostMapping("/register")
    public R<SysUser> register(@RequestBody SysUserWechat wechat,
                               @RequestParam("userName") String userName,
                               @RequestParam("email") String email)
    {
        return R.ok(wechatService.registerWechatUser(wechat, userName, email));
    }

    /** 解绑微信（归属校验+剩余登录方式检查+软删留痕，同事务）。 */
    @InnerAuth
    @PutMapping("/unbind")
    public R<Boolean> unbind(@RequestParam("userId") Long userId,
                             @RequestParam("bindId") Long bindId)
    {
        wechatService.unbindWithCheck(userId, bindId);
        return R.ok(Boolean.TRUE);
    }
}
