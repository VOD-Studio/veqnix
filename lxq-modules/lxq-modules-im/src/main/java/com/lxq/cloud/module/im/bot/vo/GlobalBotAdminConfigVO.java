package com.lxq.cloud.module.im.bot.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.Map;

/**
 * 后台管理端「全局机器人」完整配置与统计视图。
 */
@Data
public class GlobalBotAdminConfigVO
{
    private Long botUserId;

    private String botUserName;

    private String botName;

    private String botAvatar;

    private String signature;

    private String personaPrompt;

    private String personality;

    private String speakingStyleDefault;

    private String mirrorIntensity;

    private String mirrorInstruction;

    private String welcomeMessage;

    private boolean memoryAutoLearn;

    private int memoryLearnInterval;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime updateTime;

    private Map<String, Boolean> features;

    private Stats stats;

    @Data
    public static class Stats
    {
        private long totalUsers;
        private long profiledUsers;
        private long lockedUsers;
        private long totalSamples;
    }
}
