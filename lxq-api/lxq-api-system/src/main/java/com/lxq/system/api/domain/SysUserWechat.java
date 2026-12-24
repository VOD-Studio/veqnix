package com.lxq.system.api.domain;

import java.io.Serializable;
import java.util.Date;
import com.fasterxml.jackson.annotation.JsonFormat;

/**
 * 用户微信绑定对象 sys_user_wechat
 *
 * @author lxq
 */
public class SysUserWechat implements Serializable
{
    private static final long serialVersionUID = 1L;

    /** 绑定记录ID */
    private Long id;

    /** 用户ID */
    private Long userId;

    /** 微信平台（WEBSITE开放平台网站应用扫码 OA认证服务号网页授权） */
    private String platform;

    /** 微信应用appid */
    private String appid;

    /** 微信openid（应用内用户标识） */
    private String openid;

    /** 微信unionid（开放平台主体统一标识，可能为空） */
    private String unionid;

    /** 绑定时微信昵称快照 */
    private String nickname;

    /** 绑定时微信头像URL快照 */
    private String avatar;

    /** 微信性别原值（微信语义 1男 2女 0未知） */
    private String sex;

    /** 微信返回国家 */
    private String country;

    /** 微信返回省份 */
    private String province;

    /** 微信返回城市 */
    private String city;

    /** 微信返回语言 */
    private String language;

    /** 微信特权信息（JSON 数组原文，可能为空） */
    private String privilege;

    /** 绑定状态（0绑定中 1已解绑留痕） */
    private String status;

    /** 绑定时间 */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date bindTime;

    /** 解绑时间 */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date unbindTime;

    public Long getId()
    {
        return id;
    }

    public void setId(Long id)
    {
        this.id = id;
    }

    public Long getUserId()
    {
        return userId;
    }

    public void setUserId(Long userId)
    {
        this.userId = userId;
    }

    public String getPlatform()
    {
        return platform;
    }

    public void setPlatform(String platform)
    {
        this.platform = platform;
    }

    public String getAppid()
    {
        return appid;
    }

    public void setAppid(String appid)
    {
        this.appid = appid;
    }

    public String getOpenid()
    {
        return openid;
    }

    public void setOpenid(String openid)
    {
        this.openid = openid;
    }

    public String getUnionid()
    {
        return unionid;
    }

    public void setUnionid(String unionid)
    {
        this.unionid = unionid;
    }

    public String getNickname()
    {
        return nickname;
    }

    public void setNickname(String nickname)
    {
        this.nickname = nickname;
    }

    public String getAvatar()
    {
        return avatar;
    }

    public void setAvatar(String avatar)
    {
        this.avatar = avatar;
    }

    public String getSex()
    {
        return sex;
    }

    public void setSex(String sex)
    {
        this.sex = sex;
    }

    public String getCountry()
    {
        return country;
    }

    public void setCountry(String country)
    {
        this.country = country;
    }

    public String getProvince()
    {
        return province;
    }

    public void setProvince(String province)
    {
        this.province = province;
    }

    public String getCity()
    {
        return city;
    }

    public void setCity(String city)
    {
        this.city = city;
    }

    public String getLanguage()
    {
        return language;
    }

    public void setLanguage(String language)
    {
        this.language = language;
    }

    public String getPrivilege()
    {
        return privilege;
    }

    public void setPrivilege(String privilege)
    {
        this.privilege = privilege;
    }

    public String getStatus()
    {
        return status;
    }

    public void setStatus(String status)
    {
        this.status = status;
    }

    public Date getBindTime()
    {
        return bindTime;
    }

    public void setBindTime(Date bindTime)
    {
        this.bindTime = bindTime;
    }

    public Date getUnbindTime()
    {
        return unbindTime;
    }

    public void setUnbindTime(Date unbindTime)
    {
        this.unbindTime = unbindTime;
    }
}
