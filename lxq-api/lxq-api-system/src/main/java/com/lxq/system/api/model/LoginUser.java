package com.lxq.system.api.model;

import java.io.Serializable;
import java.util.Set;
import com.lxq.system.api.domain.SysUser;

/**
 * 用户信息
 *
 * @author lxq
 */
public class LoginUser implements Serializable
{
    private static final long serialVersionUID = 1L;

    /**
     * 用户唯一标识
     */
    private String token;

    /**
     * 用户名id
     */
    private Long userid;

    /**
     * 用户名
     */
    private String username;

    /**
     * 登录时间
     */
    private Long loginTime;

    /**
     * 过期时间
     */
    private Long expireTime;

    /**
     * 登录IP地址
     */
    private String ipaddr;

    /**
     * 首次登录时间。loginTime 会随续期更新，不能用来展示登录时间
     */
    private Long signInTime;

    /**
     * 是否为手机 App 会话。旧会话没有该字段，按网页处理
     */
    private boolean appSession;

    /** 仅支持受保护的设备续签 Cookie 的 App 启用。 */
    private boolean deviceSession;

    /**
     * 登录设备名称，仅供本人辨认
     */
    private String deviceName;

    /**
     * 权限列表
     */
    private Set<String> permissions;

    /**
     * 角色列表
     */
    private Set<String> roles;

    /**
     * 用户信息
     */
    private SysUser sysUser;

    public String getToken()
    {
        return token;
    }

    public void setToken(String token)
    {
        this.token = token;
    }

    public Long getUserid()
    {
        return userid;
    }

    public void setUserid(Long userid)
    {
        this.userid = userid;
    }

    public String getUsername()
    {
        return username;
    }

    public void setUsername(String username)
    {
        this.username = username;
    }

    public Long getLoginTime()
    {
        return loginTime;
    }

    public void setLoginTime(Long loginTime)
    {
        this.loginTime = loginTime;
    }

    public Long getExpireTime()
    {
        return expireTime;
    }

    public void setExpireTime(Long expireTime)
    {
        this.expireTime = expireTime;
    }

    public String getIpaddr()
    {
        return ipaddr;
    }

    public void setIpaddr(String ipaddr)
    {
        this.ipaddr = ipaddr;
    }

    public Long getSignInTime()
    {
        return signInTime;
    }

    public void setSignInTime(Long signInTime)
    {
        this.signInTime = signInTime;
    }

    public boolean isDeviceSession()
    {
        return deviceSession;
    }

    public void setDeviceSession(boolean deviceSession)
    {
        this.deviceSession = deviceSession;
    }

    public boolean isAppSession()
    {
        return appSession;
    }

    public void setAppSession(boolean appSession)
    {
        this.appSession = appSession;
    }

    public String getDeviceName()
    {
        return deviceName;
    }

    public void setDeviceName(String deviceName)
    {
        this.deviceName = deviceName;
    }

    public Set<String> getPermissions()
    {
        return permissions;
    }

    public void setPermissions(Set<String> permissions)
    {
        this.permissions = permissions;
    }

    public Set<String> getRoles()
    {
        return roles;
    }

    public void setRoles(Set<String> roles)
    {
        this.roles = roles;
    }

    public SysUser getSysUser()
    {
        return sysUser;
    }

    public void setSysUser(SysUser sysUser)
    {
        this.sysUser = sysUser;
    }
}
