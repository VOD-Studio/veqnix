package com.lxq.cloud.module.email.controller;

import com.lxq.cloud.module.email.dto.MailConfigRequest;
import com.lxq.cloud.module.email.dto.MailConfigView;
import com.lxq.cloud.module.email.service.UserMailConfigService;
import com.lxq.cloud.module.email.service.EmailRecipientService;
import com.lxq.cloud.module.email.service.EmailSendService;
import com.lxq.common.core.domain.R;
import com.lxq.common.core.event.UserModifiedEvent;
import com.lxq.common.core.exception.ServiceException;
import com.lxq.common.log.annotation.Log;
import com.lxq.common.log.enums.BusinessType;
import com.lxq.common.security.annotation.InnerAuth;
import com.lxq.common.security.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.Objects;

/** AI Agent 的邮件配置内部适配层，执行独立的 actor/target 校验。 */
@RestController
@RequestMapping("/api/mail-config/agent")
@RequiredArgsConstructor
public class MailConfigAgentController
{
    private final UserMailConfigService service;
    private final EmailRecipientService recipientService;
    private final EmailSendService sendService;
    private final ApplicationEventPublisher eventPublisher;

    @InnerAuth(isUser = true)
    @GetMapping("/{targetUserId}")
    public R<MailConfigView> get(@PathVariable Long targetUserId)
    {
        checkAccess(targetUserId);
        return R.ok(service.get(targetUserId));
    }

    /** 只返回指定账号的邮件配置、订阅和最近日志，用于普通用户安全问数。 */
    @InnerAuth(isUser = true)
    @GetMapping("/overview/{targetUserId}")
    public R<Map<String, Object>> overview(@PathVariable Long targetUserId)
    {
        checkAccess(targetUserId);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("config", service.get(targetUserId));
        data.put("subscriptions", recipientService.listForUser(targetUserId, false));
        data.put("recentSendLogs", sendService.pageLogsForUser(1, 20, targetUserId, false).getRecords());
        return R.ok(data);
    }

    @InnerAuth(isUser = true)
    @Log(title = "AI修改邮件配置", businessType = BusinessType.UPDATE)
    @PutMapping("/{targetUserId}")
    public R<Map<String, MailConfigView>> update(@PathVariable Long targetUserId,
                                                  @RequestBody MailConfigRequest request)
    {
        checkAccess(targetUserId);
        MailConfigView before = service.get(targetUserId);
        MailConfigView after = service.save(targetUserId, request);
        // 埋点在 Agent 控制器而非 UserMailConfigService.save：save 同时被本人路径（/api/mail-config）复用。
        // MailConfigView 本就不含凭据密文，明细可安全展示全部字段。
        eventPublisher.publishEvent(UserModifiedEvent.of(SecurityUtils.getUserId(), targetUserId,
                UserModifiedEvent.DOMAIN_MAIL_CONFIG, null, "（SMTP/收发规则）",
                buildMailConfigChanges(before, after)));
        return R.ok(Map.of("before", before, "after", after));
    }

    private List<UserModifiedEvent.ChangeItem> buildMailConfigChanges(MailConfigView before, MailConfigView after)
    {
        List<UserModifiedEvent.ChangeItem> changes = new ArrayList<>();
        UserModifiedEvent.ChangeItem item;
        if ((item = UserModifiedEvent.diff("SMTP 服务器", before.getSmtpHost(), after.getSmtpHost())) != null) changes.add(item);
        if ((item = UserModifiedEvent.diff("SMTP 端口", before.getSmtpPort(), after.getSmtpPort())) != null) changes.add(item);
        if ((item = UserModifiedEvent.diff("SMTP 账号", before.getSmtpUsername(), after.getSmtpUsername())) != null) changes.add(item);
        if ((item = UserModifiedEvent.diff("SMTP 加密", boolText(before.getSmtpSsl()), boolText(after.getSmtpSsl()))) != null) changes.add(item);
        if ((item = UserModifiedEvent.diff("收发规则", before.getReceiveRules(), after.getReceiveRules())) != null) changes.add(item);
        if ((item = UserModifiedEvent.diff("模板偏好", before.getTemplatePreference(), after.getTemplatePreference())) != null) changes.add(item);
        return changes;
    }

    private String boolText(Boolean value)
    {
        if (value == null)
        {
            return null;
        }
        return value ? "开启" : "关闭";
    }

    private void checkAccess(Long targetUserId)
    {
        Long actor = SecurityUtils.getUserId();
        if (!Objects.equals(actor, targetUserId) && !SecurityUtils.isAdmin(actor))
            throw new ServiceException("无权访问或修改其他用户的邮件配置");
    }
}
