package com.lxq.cloud.module.email.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lxq.cloud.module.email.entity.EmailRecipient;
import com.lxq.cloud.module.email.entity.EmailSendLog;
import com.lxq.cloud.module.email.service.EmailRecipientService;
import com.lxq.cloud.module.email.service.EmailSendService;
import com.lxq.common.core.config.SiteIntegrationConfigProvider;
import com.lxq.common.core.config.SiteIntegrationKeys;
import com.lxq.common.core.domain.R;
import com.lxq.common.core.exception.ServiceException;
import com.lxq.common.security.annotation.RequiresLogin;
import com.lxq.common.security.utils.SecurityUtils;
import com.lxq.common.log.annotation.Log;
import com.lxq.common.log.enums.BusinessType;
import jakarta.annotation.Resource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 邮件发送接口
 *
 * @author lxq
 */
@RestController
@RequestMapping("/api/email")
@RequiresLogin
public class EmailSendController {

    @Resource
    private EmailSendService emailSendService;
    @Resource
    private EmailRecipientService recipientService;

    @Autowired(required = false)
    private SiteIntegrationConfigProvider integrationConfig;

    @Value("${mail.debug.enabled:false}")
    private boolean debugEnabled;
    @Value("${mail.debug.target:}")
    private String debugTarget;

    /**
     * 调试模式状态（前端横幅显隐用）
     */
    @GetMapping("/debugStatus")
    public R<Map<String, Object>> debugStatus() {
        boolean effectiveDebug = integrationConfig == null
                ? debugEnabled
                : integrationConfig.getBoolean(SiteIntegrationKeys.MAIL_DEBUG_ENABLED, debugEnabled);
        String effectiveTarget = integrationConfig == null
                ? debugTarget
                : integrationConfig.getOrDefault(SiteIntegrationKeys.MAIL_DEBUG_TARGET, debugTarget);
        Map<String, Object> map = new HashMap<>(4);
        map.put("enabled", effectiveDebug);
        map.put("target", SecurityUtils.isAdmin() ? effectiveTarget : "");
        return R.ok(map);
    }

    /**
     * 手动发送自定义邮件（支持图片，multipart 表单）
     *
     * @param recipientId 收件人ID（与 to 二选一，优先）
     * @param to          手动输入的邮箱
     * @param subject     主题
     * @param content     HTML内容，图片占位符 {img0} {img1}...
     * @param images      图片文件（内嵌显示）
     */
    @PostMapping("/send")
    @Log(title = "个人邮件发送", businessType = BusinessType.OTHER)
    public R<Void> send(@RequestParam(required = false) Long recipientId,
                        @RequestParam(required = false) String to,
                        @RequestParam(required = false) String subject,
                        @RequestParam(required = false) String content,
                        @RequestParam(required = false) MultipartFile[] images) {
        if (recipientId != null) {
            recipientService.getForUser(recipientId, SecurityUtils.getUserId(), SecurityUtils.isAdmin());
        } else if (!SecurityUtils.isAdmin()) {
            throw new ServiceException("普通用户发送邮件时必须选择自己的收件人配置");
        }
        List<MultipartFile> imageList = images == null ? null : Arrays.asList(images);
        emailSendService.sendManual(recipientId, to, subject, content, imageList,
                SecurityUtils.getUserId(), SecurityUtils.isAdmin());
        return R.ok();
    }

    /**
     * 手动触发：给指定收件人发送天气邮件
     */
    @PostMapping("/sendWeather/{id}")
    @Log(title = "手动发送天气邮件", businessType = BusinessType.OTHER)
    public R<Void> sendWeather(@PathVariable Long id) {
        EmailRecipient recipient = recipientService.getForUser(id, SecurityUtils.getUserId(), SecurityUtils.isAdmin());
        if (!Boolean.TRUE.equals(recipient.getEnabled())) {
            throw new ServiceException("收件人已停用，不能发送: " + recipient.getName());
        }
        emailSendService.sendWeatherMail(recipient, "MANUAL");
        return R.ok();
    }

    /**
     * 手动触发：给所有启用的收件人发送天气邮件（等同定时任务）
     */
    @PostMapping("/sendWeatherAll")
    @Log(title = "全量发送天气邮件", businessType = BusinessType.OTHER)
    public R<Void> sendWeatherAll() {
        if (!SecurityUtils.isAdmin()) {
            throw new ServiceException("仅管理员可以触发全量发送");
        }
        emailSendService.sendWeatherBatch(recipientService.listEnabled(), "MANUAL");
        return R.ok();
    }

    /**
     * 发送日志分页
     */
    @GetMapping("/logs")
    public R<Page<EmailSendLog>> logs(@RequestParam(defaultValue = "1") long pageNum,
                                      @RequestParam(defaultValue = "10") long pageSize) {
        return R.ok(emailSendService.pageLogsForUser(pageNum, pageSize,
                SecurityUtils.getUserId(), SecurityUtils.isAdmin()));
    }
}
