package com.lxq.cloud.module.email.utils;

import com.lxq.common.core.config.SiteIntegrationConfigProvider;
import com.lxq.common.core.config.SiteIntegrationKeys;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;
import org.springframework.util.Assert;
import org.springframework.web.multipart.MultipartFile;

import java.io.File;
import java.util.List;

/**
 * 邮件工具类（全功能版）
 * 支持：
 * 1. QQ邮箱SSL/TLS加密
 * 2. 纯文本/HTML邮件
 * 3. 附件发送
 * 4. 内嵌resources/static图片
 */
@Slf4j
@Component
public class MailUtils {

    // 自动注入配置的发件邮箱
    @Value("${spring.mail.username:}")
    private String from;

    // 调试模式开关：开启后所有邮件只发送到调试邮箱
    @Value("${mail.debug.enabled:false}")
    private boolean debugEnabled;

    // 调试模式目标邮箱
    @Value("${mail.debug.target:}")
    private String debugTarget;

    // Spring Boot自动配置的邮件发送器
    @Autowired
    private JavaMailSender mailSender;

    // 资源加载器
    @Autowired
    private ResourceLoader resourceLoader;

    @Autowired(required = false)
    private SiteIntegrationConfigProvider integrationConfig;

    private String resolveFrom() {
        String effective = integrationConfig == null
                ? from
                : integrationConfig.getOrDefault(SiteIntegrationKeys.MAIL_SMTP_USERNAME, from);
        if (effective == null || effective.isBlank()) {
            throw new IllegalStateException("未配置发件人邮箱，请先在「系统管理 → 站点与集成配置」或环境变量设置 EMAIL_SMTP_USERNAME");
        }
        return effective.trim();
    }

    private boolean isDebugEnabled() {
        return integrationConfig == null
                ? debugEnabled
                : integrationConfig.getBoolean(SiteIntegrationKeys.MAIL_DEBUG_ENABLED, debugEnabled);
    }

    private String resolveDebugTarget() {
        return integrationConfig == null
                ? debugTarget
                : integrationConfig.getOrDefault(SiteIntegrationKeys.MAIL_DEBUG_TARGET, debugTarget);
    }

    /**
     * 调试模式下重定向收件人，防止调试时误发给真实用户
     *
     * @param to 原始收件人
     * @return 实际收件人
     */
    private String resolveTo(String to) {
        if (isDebugEnabled()) {
            String target = resolveDebugTarget();
            if (target != null && !target.isBlank()) {
                log.info("[调试模式] 邮件重定向: {} -> {}", to, target);
                return target;
            }
        }
        return to;
    }


    // ======================== 1. 纯文本邮件 ========================
    public void sendSimpleMail(String to, String subject, String text) {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(resolveFrom());
        message.setTo(resolveTo(to));
        message.setSubject(subject);
        message.setText(text);

        try {
            mailSender.send(message);
            log.info("[邮件发送成功] 纯文本 -> 收件人: {}", to);
        } catch (Exception e) {
            log.error("[邮件发送失败] 纯文本 -> 收件人: {}, 错误: {}", to, e.getMessage());
            throw new RuntimeException("邮件发送失败", e);
        }
    }

    // ======================== 2. HTML邮件 ========================
    public void sendHtmlMail(String to, String subject, String html) {
        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");

            // 设置发件人名称（避免乱码）
            helper.setFrom(new InternetAddress(resolveFrom(), "系统邮件", "UTF-8"));
            helper.setTo(resolveTo(to));
            helper.setSubject(subject);
            // true表示支持HTML
            helper.setText(html, true);

            mailSender.send(message);
            log.info("[邮件发送成功] HTML -> 收件人: {}", to);
        } catch (Exception e) {
            log.error("[邮件发送失败] HTML -> 收件人: {}, 错误: {}", to, e.getMessage());
            throw new RuntimeException("邮件发送失败", e);
        }
    }

    // ======================== 3. 带附件的邮件 ========================
    public void sendAttachmentMail(String to, String subject, String text, String... filePaths) {
        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
            helper.setFrom(new InternetAddress(resolveFrom(), "附件邮件", "UTF-8"));
            helper.setTo(resolveTo(to));
            helper.setSubject(subject);
            helper.setText(text);

            // 添加多个附件
            for (String path : filePaths) {
                File file = new File(path);
                Assert.isTrue(file.exists(), "附件不存在: " + path);
                helper.addAttachment(file.getName(), file);
            }

            mailSender.send(message);
            log.info("[邮件发送成功] 附件 -> 收件人: {}, 附件数: {}", to, filePaths.length);
        } catch (Exception e) {
            log.error("[邮件发送失败] 附件 -> 收件人: {}, 错误: {}", to, e.getMessage());
            throw new RuntimeException("邮件发送失败", e);
        }
    }

    // ======================== 4. 内嵌图片邮件 ========================
    public void sendInlineImageMail(String to, String subject, String html,
                                    String imagePath, String imageId) {
        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
            helper.setFrom(new InternetAddress(resolveFrom(), "我不想上班", "UTF-8"));
            helper.setTo(resolveTo(to));
            helper.setSubject(subject);
            helper.setText(html, true);

            // 加载static目录下的图片资源
            Resource image = resourceLoader.getResource("classpath:static/" + imagePath);
            Assert.isTrue(image.exists(), "图片不存在: static/" + imagePath);
            // 绑定图片ID与资源
            helper.addInline(imageId, image);

            mailSender.send(message);
            log.info("[邮件发送成功] 图文 -> 收件人: {}, 图片ID: {}", to, imageId);
        } catch (Exception e) {
            log.error("[邮件发送失败] 图文 -> 收件人: {}, 错误: {}", to, e.getMessage());
            throw new RuntimeException("邮件发送失败", e);
        }
    }

    // ======================== 5. 自定义图文邮件（上传的图片内嵌显示） ========================
    /**
     * 发送自定义内容邮件，支持上传多张图片内嵌到正文中。
     * 图片cid为 img0、img1...：正文中可用占位符 {img0} 指定图片位置，
     * 未使用占位符的图片会自动追加到正文末尾。
     *
     * @param to      收件人
     * @param subject 主题
     * @param html    HTML正文
     * @param images  上传的图片（可为空）
     */
    public void sendCustomMail(String to, String subject, String html,
                               List<MultipartFile> images) {
        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
            helper.setFrom(new InternetAddress(resolveFrom(), "自动邮件系统", "UTF-8"));
            helper.setTo(resolveTo(to));
            helper.setSubject(subject);

            // 第一遍：先拼装正文（替换图片占位符 {img0} {img1}...，未占位的追加到末尾）
            StringBuilder content = new StringBuilder(html == null ? "" : html);
            if (images != null) {
                for (int i = 0; i < images.size(); i++) {
                    MultipartFile image = images.get(i);
                    if (image == null || image.isEmpty()) {
                        continue;
                    }
                    String placeholder = "{img" + i + "}";
                    String imgTag = "<p><img src='cid:img" + i + "' style='max-width:100%'></p>";
                    int idx = content.indexOf(placeholder);
                    if (idx >= 0) {
                        content.replace(idx, idx + placeholder.length(), imgTag);
                    } else {
                        content.append(imgTag);
                    }
                }
            }

            // 关键：必须先 setText 再 addInline，否则 setText 会重建正文结构导致内嵌图片丢失
            helper.setText(content.toString(), true);

            // 第二遍：绑定内嵌图片 + 附件
            if (images != null) {
                for (int i = 0; i < images.size(); i++) {
                    MultipartFile image = images.get(i);
                    if (image == null || image.isEmpty()) {
                        continue;
                    }
                    String contentType = image.getContentType() == null ? "image/png" : image.getContentType();
                    // 原始文件名（无扩展名时补扩展名，部分邮箱客户端依赖扩展名渲染）
                    String fileName = image.getOriginalFilename();
                    if (fileName == null || !fileName.contains(".")) {
                        fileName = (fileName == null ? "img" + i : fileName) + "." + contentType.substring(contentType.indexOf('/') + 1);
                    }
                    // MultipartFile 每次打开新流，发送时按需读取，不复制到字节数组。
                    helper.addInline("img" + i, image, contentType);
                    // 2. 同时作为附件携带：个别邮箱客户端拦截内嵌图片时，附件仍可查看
                    helper.addAttachment(fileName, image, contentType);
                }
            }

            mailSender.send(message);
            log.info("[邮件发送成功] 自定义 -> 收件人: {}", to);
        } catch (Exception e) {
            log.error("[邮件发送失败] 自定义 -> 收件人: {}, 错误: {}", to, e.getMessage());
            throw new RuntimeException("邮件发送失败: " + e.getMessage(), e);
        }
    }
}
