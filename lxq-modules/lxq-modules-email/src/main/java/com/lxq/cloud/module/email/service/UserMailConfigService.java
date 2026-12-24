package com.lxq.cloud.module.email.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.lxq.cloud.module.email.dto.MailConfigRequest;
import com.lxq.cloud.module.email.dto.MailConfigView;
import com.lxq.cloud.module.email.entity.UserMailConfig;
import com.lxq.cloud.module.email.mapper.UserMailConfigMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
public class UserMailConfigService
{
    private final UserMailConfigMapper mapper;
    private final MailConfigCipher cipher;

    public MailConfigView get(Long userId)
    {
        return toView(find(userId), userId);
    }

    @Transactional(value = "emailTransactionManager", rollbackFor = Exception.class)
    public MailConfigView save(Long userId, MailConfigRequest request)
    {
        validate(request);
        UserMailConfig config = find(userId);
        LocalDateTime now = LocalDateTime.now();
        if (config == null)
        {
            config = new UserMailConfig();
            config.setUserId(userId);
            config.setCreateTime(now);
        }
        config.setSmtpHost(trim(request.getSmtpHost()));
        config.setSmtpPort(request.getSmtpPort());
        config.setSmtpUsername(trim(request.getSmtpUsername()));
        config.setSmtpSsl(request.getSmtpSsl() == null || request.getSmtpSsl());
        config.setReceiveRules(trim(request.getReceiveRules()));
        config.setTemplatePreference(trim(request.getTemplatePreference()));
        if (request.getSmtpPassword() != null && !request.getSmtpPassword().isBlank())
        {
            config.setSmtpPasswordEncrypted(cipher.encrypt(request.getSmtpPassword()));
        }
        config.setUpdateTime(now);
        if (config.getId() == null) mapper.insert(config); else mapper.updateById(config);
        return toView(config, userId);
    }

    private UserMailConfig find(Long userId)
    {
        return mapper.selectOne(new LambdaQueryWrapper<UserMailConfig>()
                .eq(UserMailConfig::getUserId, userId)
                .last("LIMIT 1"));
    }

    private void validate(MailConfigRequest request)
    {
        if (request == null) throw new IllegalArgumentException("邮件配置不能为空");
        if (length(request.getSmtpHost()) > 128) throw new IllegalArgumentException("SMTP 主机不能超过128字符");
        if (request.getSmtpPort() != null && (request.getSmtpPort() < 1 || request.getSmtpPort() > 65535))
            throw new IllegalArgumentException("SMTP 端口范围应为1-65535");
        if (length(request.getSmtpUsername()) > 128) throw new IllegalArgumentException("SMTP 用户名不能超过128字符");
        if (length(request.getSmtpPassword()) > 512) throw new IllegalArgumentException("SMTP 凭据过长");
        if (length(request.getReceiveRules()) > 4000) throw new IllegalArgumentException("收发规则不能超过4000字符");
        if (length(request.getTemplatePreference()) > 128) throw new IllegalArgumentException("模板偏好不能超过128字符");
    }

    private MailConfigView toView(UserMailConfig config, Long userId)
    {
        MailConfigView view = new MailConfigView();
        view.setUserId(userId);
        if (config == null) return view;
        view.setSmtpHost(config.getSmtpHost());
        view.setSmtpPort(config.getSmtpPort());
        view.setSmtpUsername(config.getSmtpUsername());
        view.setSmtpSsl(config.getSmtpSsl());
        view.setReceiveRules(config.getReceiveRules());
        view.setTemplatePreference(config.getTemplatePreference());
        view.setHasSmtpPassword(config.getSmtpPasswordEncrypted() != null && !config.getSmtpPasswordEncrypted().isBlank());
        return view;
    }

    private int length(String value) { return value == null ? 0 : value.trim().length(); }
    private String trim(String value) { return value == null ? null : value.trim(); }
}
