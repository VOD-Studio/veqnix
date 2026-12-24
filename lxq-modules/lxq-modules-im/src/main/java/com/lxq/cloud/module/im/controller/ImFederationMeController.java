package com.lxq.cloud.module.im.controller;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.lxq.cloud.module.im.federation.ImFederationPreferenceService;
import com.lxq.cloud.module.im.group.service.ImFederationControlClient;
import com.lxq.common.core.domain.R;
import com.lxq.common.security.annotation.RequiresLogin;
import com.lxq.common.security.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** 登录用户的跨站通信信息。未启用跨站服务时也可查询，无需加入任何群。 */
@RestController
@RequiresLogin
@RequiredArgsConstructor
public class ImFederationMeController
{
    private final ImFederationControlClient control;
    private final ImFederationPreferenceService preferences;

    @GetMapping("/api/im/federation/me")
    public R<Me> me()
    {
        if (!control.available()) return R.ok(new Me(false, null, false, false, false));
        long userId = SecurityUtils.getUserId();
        var settings = preferences.get(userId);
        return R.ok(new Me(true, control.localAddress(userId), settings.allowFederatedDm(),
                settings.shareReadReceipts(), settings.sharePresence()));
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Me(boolean available, String myAddress, boolean allowFederatedDm,
                     boolean shareReadReceipts, boolean sharePresence) {}
}
