package com.lxq.auth.remote;

import com.lxq.common.core.constant.SecurityConstants;
import com.lxq.common.core.domain.R;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;

/** 邮件微服务的内部验证码发送能力。 */
public interface RemoteVerificationMailService
{
    @PostMapping("/api/verification/inner/send")
    R<Void> send(@RequestParam("email") String email,
                 @RequestParam("code") String code,
                 @RequestParam("scene") String scene,
                 @RequestHeader(SecurityConstants.FROM_SOURCE) String source);
}
