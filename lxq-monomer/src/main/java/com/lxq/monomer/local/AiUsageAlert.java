package com.lxq.monomer.local;

import com.lxq.cloud.module.ai.mapper.AiUsageMapper;
import com.lxq.cloud.module.ai.service.AiUsageService;
import com.lxq.cloud.module.email.utils.MailUtils;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class AiUsageAlert
{
    private final String recipient;
    private final AiUsageService usage;
    private final AiUsageMapper mapper;
    private final MailUtils mail;

    public AiUsageAlert(@Value("${AI_USAGE_ALERT_EMAIL:}") String recipient, AiUsageService usage, AiUsageMapper mapper, MailUtils mail)
    {
        this.recipient = recipient.strip();
        this.usage = usage;
        this.mapper = mapper;
        this.mail = mail;
    }

    @Scheduled(cron = "0 15 * * * *", zone = "Asia/Shanghai")
    public void check()
    {
        if (recipient.isEmpty()) return;
        var report = usage.report(false);
        if (report.alerts().isEmpty() || mapper.claimAlert() != 1) return;
        try
        {
            mail.sendSimpleMail(recipient, "AI 模型余额与预算提醒", String.join("\n", report.alerts()));
        }
        catch (Exception e)
        {
            mapper.releaseAlert();
            LoggerFactory.getLogger(getClass()).warn("模型用量提醒发送失败，将在下一次检查时重试");
        }
    }
}
