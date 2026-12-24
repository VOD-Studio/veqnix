package com.lxq.cloud.module.email.dto;

import lombok.Data;

/** 可安全返回前端的邮件配置（永不包含凭据密文/明文）。 */
@Data
public class MailConfigView
{
    private Long userId;
    private String smtpHost;
    private Integer smtpPort;
    private String smtpUsername;
    private Boolean smtpSsl;
    private String receiveRules;
    private String templatePreference;
    private boolean hasSmtpPassword;
}
