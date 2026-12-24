package com.lxq.monomer.local;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.lxq.auth.remote.RemoteVerificationMailService;
import com.lxq.common.core.domain.R;
import com.lxq.cloud.module.email.controller.EmailVerificationController;

/**
 * 验证码邮件本地实现（原 Feign RemoteVerificationMailService → 直调 email 模块
 * EmailVerificationController，lxq-auth 的注册/找回密码流程消费）。
 *
 * @author lxq
 */
@Service
public class LocalRemoteVerificationMailService implements RemoteVerificationMailService
{
    @Autowired
    private EmailVerificationController emailVerificationController;

    @Override
    public R<Void> send(String email, String code, String scene, String source)
    {
        return InnerLocalCalls.invoke(() -> emailVerificationController.send(email, code, scene));
    }
}
