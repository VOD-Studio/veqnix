package com.lxq.auth.social;

import com.lxq.system.api.domain.SocialIdentity;

public interface SocialProvider
{
    String id();

    String displayName();

    String clientId();

    boolean available();

    boolean demo();

    String redirectUri();

    String portalOrigin();

    String authorizationUrl(String state);

    SocialIdentity exchange(String code);
}
