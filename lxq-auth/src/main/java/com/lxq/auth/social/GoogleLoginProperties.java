package com.lxq.auth.social;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("social.google")
public record GoogleLoginProperties(boolean enabled, boolean demo, String clientId, String clientSecret,
        String redirectUri, String portalOrigin, String providerBase, String authorizeUrl, String proxyUrl)
{
    @Override
    public String toString()
    {
        return "GoogleLoginProperties[enabled=" + enabled + ", demo=" + demo + "]";
    }
}
