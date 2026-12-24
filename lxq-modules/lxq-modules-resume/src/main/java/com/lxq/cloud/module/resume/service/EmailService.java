package com.lxq.cloud.module.resume.service;

import com.lxq.common.core.config.SiteIntegrationConfigProvider;
import com.lxq.common.core.config.SiteIntegrationKeys;
import jakarta.mail.internet.MimeMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * 邮件服务：模板存放于 resources/templates/mail/，
 * 文件第一行为主题，其余为正文，{{key}} 占位符替换。
 * 发送失败只记日志，不阻断流程。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EmailService {

    private final JavaMailSender mailSender;

    @Autowired(required = false)
    private SiteIntegrationConfigProvider integrationConfig;

    @Value("${hr.mail.enabled:true}")
    private boolean enabled;

    @Value("${spring.mail.username:}")
    private String from;

    @Value("${hr.mail.hr-address:}")
    private String hrAddress;

    /**
     * 发送模板邮件
     *
     * @param templateName 模板名（不含扩展名，如 reject-age）
     * @param to           收件人
     * @param variables    模板变量
     * @param attachment   附件（可为 null）
     * @return 是否发送成功
     */
    public boolean sendTemplateMail(String templateName, String to, Map<String, String> variables, File attachment) {
        boolean effectiveEnabled = integrationConfig == null
                ? enabled
                : integrationConfig.getBoolean(SiteIntegrationKeys.MAIL_HR_ENABLED, enabled);
        if (!effectiveEnabled) {
            log.info("邮件开关关闭，跳过发送: template={}, to={}", templateName, to);
            return false;
        }
        String effectiveFrom = integrationConfig == null
                ? from
                : integrationConfig.getOrDefault(SiteIntegrationKeys.MAIL_SMTP_USERNAME, from);
        String effectiveHrAddress = integrationConfig == null
                ? hrAddress
                : integrationConfig.getOrDefault(SiteIntegrationKeys.MAIL_HR_ADDRESS, hrAddress);
        try {
            String raw = new String(
                    // 显式指定本类的类加载器：fat jar 部署时异步线程的上下文类加载器
                    // 可能读不到 BOOT-INF/classes 内的模板，用本类的加载器则一定能读到
                    new ClassPathResource("templates/mail/" + templateName + ".txt",
                            EmailService.class.getClassLoader()).getInputStream().readAllBytes(),
                    StandardCharsets.UTF_8);
            int firstLineEnd = raw.indexOf('\n');
            String subject = render(raw.substring(0, firstLineEnd).trim(), variables);
            String body = render(raw.substring(firstLineEnd + 1), variables);

            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, attachment != null, "UTF-8");
            helper.setFrom(effectiveFrom);
            helper.setTo(to);
            helper.setSubject(subject);
            helper.setText(body, false);
            if (effectiveHrAddress != null && !effectiveHrAddress.isBlank() && !effectiveHrAddress.equalsIgnoreCase(to)) {
                helper.setCc(effectiveHrAddress);
            }
            if (attachment != null && attachment.exists()) {
                helper.addAttachment(attachment.getName(), new FileSystemResource(attachment));
            }
            mailSender.send(message);
            log.info("邮件发送成功: template={}, to={}", templateName, to);
            return true;
        } catch (Exception e) {
            log.error("邮件发送失败（不阻断流程）: template={}, to={}, error={}", templateName, to, e.getMessage());
            return false;
        }
    }

    private String render(String template, Map<String, String> variables) {
        String result = template;
        for (Map.Entry<String, String> entry : variables.entrySet()) {
            result = result.replace("{{" + entry.getKey() + "}}",
                    entry.getValue() == null ? "" : entry.getValue());
        }
        return result;
    }
}
