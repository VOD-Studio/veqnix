package com.lxq.auth.wechat;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 微信登录配置（application.yml wechat.* 前缀）
 *
 * <p>本期仅开放平台网站应用扫码（WEBSITE）可用；认证服务号网页授权（OA）
 * 配置位预留，enabled=false 时不暴露任何入口。</p>
 *
 * @author lxq
 */
@Component
@ConfigurationProperties(prefix = "wechat")
public class WechatProperties
{
    /** 开放平台网站应用（PC 扫码登录） */
    private Website website = new Website();

    /** 认证服务号（微信内网页授权，预留） */
    private Oa oa = new Oa();

    /** 后端回调基址（拼 redirect_uri 用）：生产示例 https://example.com/prod-api */
    private String redirectBase = "";

    /** 前端门户基址（回调后 302 跳转用）：生产示例 https://example.com */
    private String portalBase = "";

    public static class Website
    {
        /** 是否启用（appid/secret 配齐后置 true） */
        private boolean enabled = false;
        private String appid = "";
        private String secret = "";

        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
        public String getAppid() { return appid; }
        public void setAppid(String appid) { this.appid = appid; }
        public String getSecret() { return secret; }
        public void setSecret(String secret) { this.secret = secret; }
    }

    public static class Oa
    {
        private boolean enabled = false;
        private String appid = "";
        private String secret = "";

        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
        public String getAppid() { return appid; }
        public void setAppid(String appid) { this.appid = appid; }
        public String getSecret() { return secret; }
        public void setSecret(String secret) { this.secret = secret; }
    }

    public Website getWebsite() { return website; }
    public void setWebsite(Website website) { this.website = website; }
    public Oa getOa() { return oa; }
    public void setOa(Oa oa) { this.oa = oa; }
    public String getRedirectBase() { return redirectBase; }
    public void setRedirectBase(String redirectBase) { this.redirectBase = redirectBase; }
    public String getPortalBase() { return portalBase; }
    public void setPortalBase(String portalBase) { this.portalBase = portalBase; }
}
