package com.lxq.system.api;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import java.util.List;
import java.util.Map;
import com.lxq.common.core.constant.SecurityConstants;
import com.lxq.common.core.constant.ServiceNameConstants;
import com.lxq.common.core.domain.R;
import com.lxq.system.api.domain.SysUser;
import com.lxq.system.api.domain.SysUserWechat;
import com.lxq.system.api.model.LoginUser;

/**
 * 用户服务
 * 
 * @author lxq
 */
public interface RemoteUserService
{
    /**
     * 通过用户名查询用户信息
     *
     * @param username 用户名
     * @param source 请求来源
     * @return 结果
     */
    @GetMapping("/user/info/{username}")
    public R<LoginUser> getUserInfo(@PathVariable("username") String username, @RequestHeader(SecurityConstants.FROM_SOURCE) String source);

    /**
     * 注册用户信息
     *
     * @param sysUser 用户信息
     * @param source 请求来源
     * @return 结果
     */
    @PostMapping("/user/register")
    public R<Boolean> registerUserInfo(@RequestBody SysUser sysUser, @RequestHeader(SecurityConstants.FROM_SOURCE) String source);

    /**
     * 记录用户登录IP地址和登录时间
     *
     * @param sysUser 用户信息
     * @param source 请求来源
     * @return 结果
     */
    @PutMapping("/user/recordlogin")
    public R<Boolean> recordUserLogin(@RequestBody SysUser sysUser, @RequestHeader(SecurityConstants.FROM_SOURCE) String source);

    /** 认证中心按邮箱查找账号（仅内部调用）。 */
    @GetMapping("/user/by-email")
    public R<SysUser> getUserByEmail(@RequestParam("email") String email,
                                     @RequestHeader(SecurityConstants.FROM_SOURCE) String source);

    /** 认证中心完成邮箱校验后重置密码（password 已 BCrypt 加密）。 */
    @PutMapping("/user/reset-by-email")
    public R<Boolean> resetPasswordByEmail(@RequestParam("userId") Long userId,
                                           @RequestParam("email") String email,
                                           @RequestParam("password") String password,
                                           @RequestHeader(SecurityConstants.FROM_SOURCE) String source);

    /**
     * 注册字段可用性预检：按传入的用户名/邮箱/手机号返回是否未被占用（仅内部调用）
     *
     * @param sysUser 待检查字段（只取 userName/email/phonenumber）
     * @param source 请求来源
     * @return key 为字段名，value 为 true（可用）/false（已占用）
     */
    @PostMapping("/user/availability")
    public R<Map<String, Boolean>> checkRegisterAvailability(@RequestBody SysUser sysUser,
                                                             @RequestHeader(SecurityConstants.FROM_SOURCE) String source);

    /** 认证中心按邮箱查找账号并组装 LoginUser（邮箱登录用，仅内部调用）。 */
    @GetMapping("/user/info-by-email")
    public R<LoginUser> getUserInfoByEmail(@RequestParam("email") String email,
                                           @RequestHeader(SecurityConstants.FROM_SOURCE) String source);

    /** 认证中心用手机号形式的标识登录，账号优先，其次匹配唯一手机号（仅内部调用）。 */
    @GetMapping("/user/info-by-username-or-phone")
    R<LoginUser> getUserInfoByUsernameOrPhone(@RequestParam("identifier") String identifier,
                                               @RequestHeader(SecurityConstants.FROM_SOURCE) String source);

    /** 认证中心按用户ID查找账号并组装 LoginUser（微信登录命中绑定用，仅内部调用）。 */
    @GetMapping("/user/info-by-id/{userId}")
    public R<LoginUser> getUserInfoById(@PathVariable("userId") Long userId,
                                        @RequestHeader(SecurityConstants.FROM_SOURCE) String source);

    /** 用户名是否未被占用（微信建号生成 wx_ 用户名查重，仅内部调用）。 */
    @GetMapping("/user/check-username")
    public R<Boolean> checkUserNameAvailable(@RequestParam("userName") String userName,
                                             @RequestHeader(SecurityConstants.FROM_SOURCE) String source);

    /** 绑定/换绑本人邮箱并置已验证（仅内部调用；邮箱占用校验在系统服务内）。 */
    @PutMapping("/user/bind-email")
    public R<Boolean> bindUserEmail(@RequestParam("userId") Long userId,
                                    @RequestParam("email") String email,
                                    @RequestHeader(SecurityConstants.FROM_SOURCE) String source);

    /** 为无密码账号设置密码（password 已 BCrypt 加密，仅内部调用；已有密码账号拒绝）。 */
    @PutMapping("/user/set-password")
    public R<Boolean> setPassword(@RequestParam("userId") Long userId,
                                  @RequestParam("password") String password,
                                  @RequestHeader(SecurityConstants.FROM_SOURCE) String source);

    /** 在账号行锁内移除已验证的密码。 */
    @PutMapping("/user/remove-password")
    public R<Boolean> removePassword(@RequestParam("userId") Long userId,
                                     @RequestParam("currentPassword") String currentPassword,
                                     @RequestHeader(SecurityConstants.FROM_SOURCE) String source);

    /** 按微信身份查活跃绑定：优先 unionid 全局定位，无 unionid 降级 platform+appid+openid（仅内部调用）。 */
    @PostMapping("/user/wechat/find-active")
    public R<SysUserWechat> findWechatBinding(@RequestBody SysUserWechat probe,
                                              @RequestHeader(SecurityConstants.FROM_SOURCE) String source);

    /** 查用户当前活跃微信绑定列表（仅内部调用）。 */
    @GetMapping("/user/wechat/binding/{userId}")
    public R<List<SysUserWechat>> listWechatBinding(@PathVariable("userId") Long userId,
                                                    @RequestHeader(SecurityConstants.FROM_SOURCE) String source);

    /** 已有账号绑定微信（同事务写入绑定表，撞唯一键返回失败，仅内部调用）。 */
    @PutMapping("/user/wechat/bind")
    public R<Boolean> bindWechat(@RequestParam("userId") Long userId,
                                 @RequestBody SysUserWechat wechat,
                                 @RequestHeader(SecurityConstants.FROM_SOURCE) String source);

    /** 微信新用户建号并绑定（同事务：建号+绑定+邮箱已验证，仅内部调用）。 */
    @PostMapping("/user/wechat/register")
    public R<SysUser> registerWechatUser(@RequestBody SysUserWechat wechat,
                                         @RequestParam("userName") String userName,
                                         @RequestParam("email") String email,
                                         @RequestHeader(SecurityConstants.FROM_SOURCE) String source);

    /** 解绑微信（同事务：身份校验由认证中心完成，系统服务做剩余登录方式检查，仅内部调用）。 */
    @PutMapping("/user/wechat/unbind")
    public R<Boolean> unbindWechat(@RequestParam("userId") Long userId,
                                   @RequestParam("bindId") Long bindId,
                                   @RequestHeader(SecurityConstants.FROM_SOURCE) String source);
}
