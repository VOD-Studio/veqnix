package com.lxq.system.service;

import java.util.List;
import com.lxq.system.api.domain.SysUser;
import com.lxq.system.api.domain.SysUserWechat;

/**
 * 用户微信绑定 服务层
 *
 * @author lxq
 */
public interface ISysUserWechatService
{
    /**
     * 按微信身份查活跃绑定：优先 unionid 全局定位，无 unionid 降级 platform+appid+openid
     *
     * @param probe 含 platform/appid/openid/unionid 的探测对象
     * @return 活跃绑定，未命中返回 null
     */
    public SysUserWechat findActiveBinding(SysUserWechat probe);

    /**
     * 查用户当前活跃微信绑定列表
     *
     * @param userId 用户ID
     * @return 绑定列表
     */
    public List<SysUserWechat> listActiveByUserId(Long userId);

    /**
     * 已有账号绑定微信（同事务；同平台已有活跃绑定或微信已被其他账号绑定时拒绝）
     *
     * @param userId 用户ID
     * @param wechat 微信身份快照（不含 userId）
     */
    public void bindWechat(Long userId, SysUserWechat wechat);

    /**
     * 微信新用户建号并绑定（同事务：占用校验→建号→默认角色→邮箱已验证→绑定）
     *
     * @param wechat 微信身份快照（不含 userId）
     * @param userName 认证中心生成的唯一登录名（wx_ 前缀）
     * @param email 已通过验证码校验的邮箱
     * @return 建好的用户（含 userId）
     */
    public SysUser registerWechatUser(SysUserWechat wechat, String userName, String email);

    /**
     * 解绑微信（同事务：归属校验→剩余登录方式检查→软删留痕）
     *
     * @param userId 用户ID
     * @param bindId 绑定记录ID
     */
    public void unbindWithCheck(Long userId, Long bindId);
}
