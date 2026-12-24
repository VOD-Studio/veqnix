package com.lxq.cloud.module.email.schedule;

import com.lxq.cloud.module.email.entity.EmailRecipient;
import com.lxq.cloud.module.email.service.EmailRecipientService;
import com.lxq.cloud.module.email.service.EmailSendService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 定时天气邮件任务：每天早上7点给数据库中所有启用的收件人发送天气邮件
 *
 * @author lxq
 */
@Component
@Slf4j
public class EmailWeatherScheduleTask {

    @Resource
    private EmailRecipientService recipientService;
    @Resource
    private EmailSendService emailSendService;

    /**
     * 每天早上7点，给所有启用的收件人发送天气邮件
     */
    @Scheduled(cron = "0 0 7 1/1 * ?")
    public void sendWeatherMailToAllRecipients() {
        List<EmailRecipient> recipients = recipientService.listEnabled();
        log.info("定时任务启动，共 {} 个启用收件人", recipients.size());
        emailSendService.sendWeatherBatch(recipients, "SCHEDULED");
    }
}
