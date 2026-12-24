package com.lxq.cloud.module.email.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 用户级邮件连接、规则与模板偏好。 */
@Data
@TableName("user_mail_config")
public class UserMailConfig
{
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    private String smtpHost;
    private Integer smtpPort;
    private String smtpUsername;
    private String smtpPasswordEncrypted;
    private Boolean smtpSsl;
    private String receiveRules;
    private String templatePreference;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
