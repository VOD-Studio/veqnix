package com.lxq.auth.social;

import com.lxq.common.core.exception.ServiceException;
import com.lxq.system.api.domain.SocialIdentity;
import org.springframework.stereotype.Component;

/** 手机 QQ 保留独立的 OpenID，跨应用登录仅接受腾讯返回的 UnionID。 */
@Component
public class QqAndroidProvider implements SocialProvider
{
    static final String ID = "qqandroid";
    private final QqLoginProvider web;
    private final QqLoginProperties properties;

    public QqAndroidProvider(QqLoginProvider web, QqLoginProperties properties)
    {
        this.web = web;
        this.properties = properties;
    }

    public String id() { return ID; }
    public String displayName() { return "手机 QQ"; }
    public String clientId() { return properties.androidClientId(); }
    public boolean demo() { return false; }
    public String redirectUri() { return web.redirectUri(); }
    public String portalOrigin() { return web.portalOrigin(); }
    public boolean available()
    {
        return web.available() && properties.mobileConfigured();
    }

    public String authorizationUrl(String state) { throw new ServiceException("请从安卓客户端发起手机 QQ 授权"); }
    public SocialIdentity exchange(String code) { throw new ServiceException("手机 QQ 不接受网页回调"); }

    SocialIdentity verify(String token)
    {
        if (!available()) throw new ServiceException("手机 QQ 登录暂未开放");
        return web.androidIdentity(token);
    }
}
