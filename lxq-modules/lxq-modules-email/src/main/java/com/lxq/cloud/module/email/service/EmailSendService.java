package com.lxq.cloud.module.email.service;

import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONObject;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lxq.cloud.module.email.entity.EmailRecipient;
import com.lxq.cloud.module.email.entity.EmailSendLog;
import com.lxq.cloud.module.email.mapper.EmailSendLogMapper;
import com.lxq.cloud.module.email.utils.MailUtils;
import com.lxq.cloud.module.email.utils.WeatherUtil;
import com.lxq.common.core.config.SiteIntegrationConfigProvider;
import com.lxq.common.core.config.SiteIntegrationKeys;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.TextStyle;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 邮件发送服务（定时天气邮件 + 手动自定义邮件）
 *
 * @author lxq
 */
@Slf4j
@Service
public class EmailSendService {

    private static final int MAX_INLINE_IMAGES = 5;
    private static final long MAX_INLINE_IMAGE_BYTES = 2L * 1024 * 1024;
    private static final int MAX_CONTENT_LENGTH = 100_000;
    private static final Pattern EMAIL = Pattern.compile("^[\\w.%+-]+@[\\w-]+(?:\\.[\\w-]+)+$");

    private record WeatherLocation(String city, String province) {}

    @Resource
    private MailUtils mailUtils;
    @Resource
    private WeatherUtil weatherUtil;
    @Resource
    private EmailSendLogMapper sendLogMapper;
    @Resource
    private EmailRecipientService recipientService;

    @Autowired(required = false)
    private SiteIntegrationConfigProvider integrationConfig;

    @Value("${mail.debug.enabled:false}")
    private boolean debugEnabled;
    @Value("${mail.debug.target:}")
    private String debugTarget;

    /**
     * 手动发送自定义邮件（支持图片）
     *
     * @param recipientId 收件人ID（与 to 二选一，优先使用）
     * @param to          手动输入的邮箱地址
     * @param subject     主题
     * @param content     HTML内容（图片占位符 {img0} {img1}...）
     * @param images      图片附件（内嵌显示）
     */
    public void sendManual(Long recipientId, String to, String subject,
                           String content, List<MultipartFile> images,
                           Long actorUserId, boolean admin) {
        EmailRecipient recipient = null;
        if (recipientId != null) {
            recipient = recipientService.getForUser(recipientId, actorUserId, admin);
            if (!Boolean.TRUE.equals(recipient.getEnabled())) {
                throw new RuntimeException("收件人已停用，不能发送: " + recipient.getName());
            }
            to = recipient.getEmail();
        }
        else if (!admin) {
            throw new RuntimeException("普通用户发送邮件时必须选择自己的收件人配置");
        }
        if (StrUtil.isBlank(to)) {
            throw new RuntimeException("收件人邮箱不能为空");
        }
        to = to.trim().toLowerCase(Locale.ROOT);
        if (to.length() > 128 || !EMAIL.matcher(to).matches()) {
            throw new RuntimeException("收件人邮箱格式不正确");
        }
        if (StrUtil.isBlank(subject)) {
            subject = "来自自动邮件系统的消息";
        }
        subject = subject.trim();
        if (subject.length() > 255) throw new RuntimeException("邮件主题不能超过255个字符");
        content = content == null ? "" : content;
        if (content.length() > MAX_CONTENT_LENGTH) throw new RuntimeException("邮件正文不能超过100000个字符");
        validateInlineImages(images);

        EmailSendLog sendLog = buildLog(recipientId, to, subject, content, "MANUAL");
        try {
            mailUtils.sendCustomMail(to, subject, content, images);
            sendLog.setStatus("SUCCESS");
        } catch (Exception e) {
            sendLog.setStatus("FAIL");
            sendLog.setErrorMsg(e.getMessage());
            sendLogMapper.insert(sendLog);
            throw e;
        }
        sendLogMapper.insert(sendLog);
    }

    private void validateInlineImages(List<MultipartFile> images) {
        if (images == null) return;
        if (images.size() > MAX_INLINE_IMAGES) throw new RuntimeException("内嵌图片最多上传5张");
        for (MultipartFile image : images) {
            if (image == null || image.isEmpty()) continue;
            if (image.getSize() > MAX_INLINE_IMAGE_BYTES) throw new RuntimeException("单张内嵌图片不能超过2MB");
            String type = image.getContentType();
            if (type == null || !(type.equalsIgnoreCase("image/jpeg") || type.equalsIgnoreCase("image/png")
                    || type.equalsIgnoreCase("image/webp") || type.equalsIgnoreCase("image/gif"))) {
                throw new RuntimeException("内嵌附件仅支持 jpg/png/webp/gif 图片");
            }
        }
    }

    /**
     * 给单个收件人发送天气邮件
     *
     * @param recipient 收件人
     * @param sendType  发送类型：SCHEDULED-定时任务 / MANUAL-手动触发
     */
    public void sendWeatherMail(EmailRecipient recipient, String sendType) {
        sendWeatherMail(recipient, sendType, new HashMap<>());
    }

    /** 同批次的同一城市复用已成功获取的天气，保留每位收件人的独立发送记录。 */
    public void sendWeatherBatch(List<EmailRecipient> recipients, String sendType) {
        Map<WeatherLocation, String> descriptions = new HashMap<>();
        for (EmailRecipient recipient : recipients) {
            try {
                sendWeatherMail(recipient, sendType, descriptions);
            } catch (RuntimeException e) {
                if (!"SCHEDULED".equals(sendType)) {
                    throw e;
                }
                log.error("发送邮件失败: {}", recipient.getEmail(), e);
            }
        }
    }

    private void sendWeatherMail(EmailRecipient recipient, String sendType, Map<WeatherLocation, String> descriptions) {
        LocalDate today = LocalDate.now();
        DayOfWeek dayOfWeek = today.getDayOfWeek();
        String chineseDayOfWeek = dayOfWeek.getDisplayName(TextStyle.FULL_STANDALONE, Locale.CHINA);
        String toChineseDateTime = formatToChineseDateTime(LocalDateTime.now());

        String subject = "你好," + recipient.getName() + "！";
        StringBuilder emailContent = new StringBuilder();
        try {
            WeatherLocation location = new WeatherLocation(recipient.getCity(), recipient.getProvince());
            String realWeatherStr = weatherDescription(location, descriptions);

            // 只有周六或周日才添加红色文字
            if (dayOfWeek == DayOfWeek.SATURDAY || dayOfWeek == DayOfWeek.SUNDAY) {
                emailContent.append("<p><h2><span style='color: red;'>不会以为今天周末就不给你发了吧！！！</span></h2></p>");
            }
            emailContent.append("<p>今天是：").append(toChineseDateTime).append("。祝小牛马一天都开开心心，本系统每天准点叫您起床受罪。</p>")
                    .append("<p>").append(recipient.getCity()).append("今日天气：").append(realWeatherStr).append("</p>")
                    .append("<p><img src='cid:weatherImg'></p>");

            mailUtils.sendInlineImageMail(recipient.getEmail(), subject, emailContent.toString(),
                    "pic/" + chineseDayOfWeek + ".png", "weatherImg");
            saveLog(buildLog(recipient.getId(), recipient.getEmail(), subject, emailContent.toString(), sendType)
                    .setStatus("SUCCESS"));
        } catch (Exception e) {
            log.error("发送天气邮件失败: {}", recipient.getEmail(), e);
            saveLog(buildLog(recipient.getId(), recipient.getEmail(), subject, emailContent.toString(), sendType)
                    .setStatus("FAIL")
                    .setErrorMsg(e.getMessage()));
        }
    }

    private String weatherDescription(WeatherLocation location, Map<WeatherLocation, String> descriptions) {
        String existing = descriptions.get(location);
        if (existing != null) {
            return existing;
        }
        JSONObject cityLookup = weatherUtil.selectCityCode(location.city(), location.province());
        JSONObject found = (JSONObject) cityLookup.getJSONArray("location").get(0);
        JSONObject weather = weatherUtil.getRealWeather(found.getStr("id"));
        if (!"200".equals(weather.getStr("code"))) {
            return "获取天气数据失败";
        }
        String description = generateWeatherDescription(weather.getJSONObject("now"));
        descriptions.put(location, description);
        return description;
    }

    /**
     * 分页查询发送日志（按时间倒序）
     */
    public Page<EmailSendLog> pageLogs(long pageNum, long pageSize) {
        return sendLogMapper.selectPage(new Page<>(pageNum, pageSize),
                new LambdaQueryWrapper<EmailSendLog>().orderByDesc(EmailSendLog::getId));
    }

    public Page<EmailSendLog> pageLogsForUser(long pageNum, long pageSize, Long userId, boolean admin) {
        if (admin) {
            return pageLogs(pageNum, pageSize);
        }
        return sendLogMapper.selectPageForUser(new Page<>(pageNum, pageSize), userId);
    }

    private EmailSendLog buildLog(Long recipientId, String to, String subject, String content, String sendType) {
        EmailSendLog sendLog = new EmailSendLog();
        sendLog.setRecipientId(recipientId);
        // 调试模式下记录实际发送的邮箱，方便核对
        boolean effectiveDebug = integrationConfig == null
                ? debugEnabled
                : integrationConfig.getBoolean(SiteIntegrationKeys.MAIL_DEBUG_ENABLED, debugEnabled);
        String effectiveTarget = integrationConfig == null
                ? debugTarget
                : integrationConfig.getOrDefault(SiteIntegrationKeys.MAIL_DEBUG_TARGET, debugTarget);
        sendLog.setEmail(effectiveDebug && effectiveTarget != null && !effectiveTarget.isBlank()
                ? effectiveTarget + "(原:" + to + ")" : to);
        sendLog.setSubject(subject);
        sendLog.setContent(content);
        sendLog.setSendType(sendType);
        sendLog.setSendTime(LocalDateTime.now());
        return sendLog;
    }

    private void saveLog(EmailSendLog sendLog) {
        sendLogMapper.insert(sendLog);
    }

    /**
     * 组装今日天气信息
     */
    private String generateWeatherDescription(JSONObject now) {
        String obsTime = now.getStr("obsTime").replace("T", " ").replace("+08:00", "");

        return String.format(
                "<p>截至北京时间：%s</p>" +
                        "<p>天气：%s</p>" +
                        "<p>温度：%s℃（体感温度：%s℃）</p>" +
                        "<p>风向：%s（%s级，风速%s公里/小时）</p>" +
                        "<p>湿度：%s%%</p>" +
                        "<p>降水量：%s毫米</p>" +
                        "<p>气压：%s百帕</p>" +
                        "<p>能见度：%s公里</p>" +
                        "<p>云量：%s%%</p>" +
                        "<p>露点温度：%s℃</p>",
                obsTime,
                now.getStr("text"),
                now.getStr("temp"),
                now.getStr("feelsLike"),
                now.getStr("windDir"),
                now.getStr("windScale"),
                now.getStr("windSpeed"),
                now.getStr("humidity"),
                now.getStr("precip"),
                now.getStr("pressure"),
                now.getStr("vis"),
                now.getStr("cloud"),
                now.getStr("dew")
        );
    }

    public static String formatToChineseDateTime(LocalDateTime dateTime) {
        // 中文星期映射
        String[] chineseWeekDays = {"日", "一", "二", "三", "四", "五", "六"};
        String chineseDayOfWeek = chineseWeekDays[dateTime.getDayOfWeek().getValue() % 7];

        // 中文时间段（上午/下午/晚上）
        String timePeriod;
        int hour = dateTime.getHour();
        if (hour >= 5 && hour < 12) {
            timePeriod = "上午";
        } else if (hour >= 12 && hour < 18) {
            timePeriod = "下午";
        } else {
            timePeriod = "晚上";
        }

        // 12小时制的小时
        int twelveHour = hour % 12;
        if (twelveHour == 0) {
            twelveHour = 12;
        }

        // 构建最终字符串
        return String.format("%d年%d月%d日 星期%s %s%s点%s分",
                dateTime.getYear(),
                dateTime.getMonthValue(),
                dateTime.getDayOfMonth(),
                chineseDayOfWeek,
                timePeriod,
                twelveHour,
                dateTime.getMinute() < 10 ? "0" + dateTime.getMinute() : dateTime.getMinute());
    }
}
