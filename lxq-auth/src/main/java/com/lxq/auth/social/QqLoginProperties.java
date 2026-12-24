package com.lxq.auth.social;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("social.qq")
public record QqLoginProperties(boolean enabled, boolean demo, String clientId, String clientSecret,
        String redirectUri, String portalOrigin, String providerBase, String authorizeUrl,
        String androidClientId, boolean webUnionEnabled, boolean unionEnabled)
{
    boolean mobileConfigured()
    {
        return !demo && androidClientId != null && androidClientId.matches("[0-9]{5,20}")
                && !androidClientId.equals(clientId);
    }

    String unionScope(String provider)
    {
        boolean enabled = unionEnabled || (webUnionEnabled && "qq".equals(provider));
        return enabled && mobileConfigured() ? clientId + ":" + androidClientId : null;
    }
}
