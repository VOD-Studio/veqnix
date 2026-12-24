package com.lxq.cloud.module.email.controller;

import com.lxq.cloud.module.email.dto.MailConfigRequest;
import com.lxq.cloud.module.email.dto.MailConfigView;
import com.lxq.cloud.module.email.service.UserMailConfigService;
import com.lxq.common.core.domain.R;
import com.lxq.common.log.annotation.Log;
import com.lxq.common.log.enums.BusinessType;
import com.lxq.common.security.annotation.RequiresLogin;
import com.lxq.common.security.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 当前用户的 SMTP、收发规则和模板偏好。 */
@RestController
@RequestMapping("/api/mail-config")
@RequiresLogin
@RequiredArgsConstructor
@Tag(name = "个人邮件配置")
public class UserMailConfigController
{
    private final UserMailConfigService service;

    @GetMapping
    @Operation(summary = "读取当前用户邮件配置（不返回 SMTP 密码）")
    public R<MailConfigView> get()
    {
        return R.ok(service.get(SecurityUtils.getUserId()));
    }

    @Log(title = "个人邮件配置", businessType = BusinessType.UPDATE)
    @PutMapping
    @Operation(summary = "保存当前用户邮件配置（SMTP 密码 AES-GCM 加密）")
    public R<MailConfigView> update(@RequestBody MailConfigRequest request)
    {
        return R.ok(service.save(SecurityUtils.getUserId(), request));
    }
}
