package com.lxq.cloud.module.email.dto;

import lombok.Data;

/** 用户提交的邮件配置；空 smtpPassword 表示保留已有密钥。 */
@Data
public class MailConfigRequest
{
    private String smtpHost;
    private Integer smtpPort;
    private String smtpUsername;
    private String smtpPassword;
    private Boolean smtpSsl;
    private String receiveRules;
    private String templatePreference;
}
