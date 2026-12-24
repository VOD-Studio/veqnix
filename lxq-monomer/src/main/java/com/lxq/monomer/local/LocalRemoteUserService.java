package com.lxq.monomer.local;

import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.lxq.common.core.domain.R;
import com.lxq.system.api.RemoteUserService;
import com.lxq.system.api.domain.SysUser;
import com.lxq.system.api.domain.SysUserWechat;
import com.lxq.system.api.model.LoginUser;
import com.lxq.system.controller.SysUserController;
import com.lxq.system.controller.SysUserWechatController;

/**
 * 用户服务本地实现（原 Feign RemoteUserService → 直调 system 模块 SysUserController；
 * system 模块与 api 模块共用 com.lxq.system.api.domain.SysUser，无需类型转换）。
 *
 * @author lxq
 */
@Service
public class LocalRemoteUserService implements RemoteUserService
{
    @Autowired
    private SysUserController sysUserController;

    @Autowired
    private SysUserWechatController sysUserWechatController;

    @Override
    public R<LoginUser> getUserInfo(String username, String source)
    {
        return InnerLocalCalls.invoke(() -> sysUserController.info(username));
    }

    @Override
    public R<Boolean> registerUserInfo(SysUser sysUser, String source)
    {
        return InnerLocalCalls.invoke(() -> sysUserController.register(sysUser));
    }

    @Override
    public R<Boolean> recordUserLogin(SysUser sysUser, String source)
    {
        return InnerLocalCalls.invoke(() -> sysUserController.recordlogin(sysUser));
    }

    @Override
    public R<SysUser> getUserByEmail(String email, String source)
    {
        return InnerLocalCalls.invoke(() -> sysUserController.byEmail(email));
    }

    @Override
    public R<Boolean> resetPasswordByEmail(Long userId, String email, String encryptedPassword, String source)
    {
        return InnerLocalCalls.invoke(() -> sysUserController.resetByEmail(userId, email, encryptedPassword));
    }

    @Override
    public R<Map<String, Boolean>> checkRegisterAvailability(SysUser sysUser, String source)
    {
        return InnerLocalCalls.invoke(() -> sysUserController.registerAvailability(sysUser));
    }

    @Override
    public R<LoginUser> getUserInfoByEmail(String email, String source)
    {
        return InnerLocalCalls.invoke(() -> sysUserController.infoByEmail(email));
    }

    @Override
    public R<LoginUser> getUserInfoByUsernameOrPhone(String identifier, String source)
    {
        return InnerLocalCalls.invoke(() -> sysUserController.infoByUsernameOrPhone(identifier));
    }

    @Override
    public R<LoginUser> getUserInfoById(Long userId, String source)
    {
        return InnerLocalCalls.invoke(() -> sysUserController.infoById(userId));
    }

    @Override
    public R<Boolean> checkUserNameAvailable(String userName, String source)
    {
        return InnerLocalCalls.invoke(() -> sysUserController.checkUserName(userName));
    }

    @Override
    public R<Boolean> bindUserEmail(Long userId, String email, String source)
    {
        return InnerLocalCalls.invoke(() -> sysUserController.bindEmail(userId, email));
    }

    @Override
    public R<Boolean> setPassword(Long userId, String encryptedPassword, String source)
    {
        return InnerLocalCalls.invoke(() -> sysUserController.setPassword(userId, encryptedPassword));
    }

    @Override
    public R<Boolean> removePassword(Long userId, String currentPassword, String source)
    {
        return InnerLocalCalls.invoke(() -> sysUserController.removePassword(userId, currentPassword));
    }

    @Override
    public R<SysUserWechat> findWechatBinding(SysUserWechat probe, String source)
    {
        return InnerLocalCalls.invoke(() -> sysUserWechatController.findActive(probe));
    }

    @Override
    public R<List<SysUserWechat>> listWechatBinding(Long userId, String source)
    {
        return InnerLocalCalls.invoke(() -> sysUserWechatController.binding(userId));
    }

    @Override
    public R<Boolean> bindWechat(Long userId, SysUserWechat wechat, String source)
    {
        return InnerLocalCalls.invoke(() -> sysUserWechatController.bind(userId, wechat));
    }

    @Override
    public R<SysUser> registerWechatUser(SysUserWechat wechat, String userName, String email, String source)
    {
        return InnerLocalCalls.invoke(() -> sysUserWechatController.register(wechat, userName, email));
    }

    @Override
    public R<Boolean> unbindWechat(Long userId, Long bindId, String source)
    {
        return InnerLocalCalls.invoke(() -> sysUserWechatController.unbind(userId, bindId));
    }
}
