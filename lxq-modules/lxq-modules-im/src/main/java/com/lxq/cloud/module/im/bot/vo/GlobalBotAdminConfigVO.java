package com.lxq.cloud.module.im.bot.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;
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

    private int groupMemoryLearnInterval;

    private List<String> styleLearnExclusions;

    private String styleLearnCustomExclusions;

    private String triggerMode;

    private boolean coverAllGroups;

    private boolean allowAiOpinion;

    private boolean replyToBotEnabled;

    private boolean autoSummaryEnabled;

    private String replyStyleMode;

    /** 0 表示无限制 */
    private int groupCooldownSeconds;

    /** 0 表示无限制 */
    private int groupWindowMaxReplies;

    private boolean quietHoursEnabled;

    private String quietHoursStart;

    private String quietHoursEnd;

    private int followupListenMessages;

    private int followupListenTtlSeconds;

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
        private long memorizedGroups;
        private long lockedGroupMemories;
        private long totalGroups;
        private long whitelistedGroups;
        private long disabledGroups;
        private long throttledGroups;
        private long todayReplies;
        private long todayProactiveReplies;
        private long todayFollowupReplies;
        private int helpfulRate;
    }
}
