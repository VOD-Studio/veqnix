package com.lxq.cloud.module.im.bot.dto;

import lombok.Data;

import java.util.List;

@Data
public class UpdateGlobalBotConfigRequest
{
    private String botName;

    private String botAvatar;

    private String signature;

    private String personaPrompt;

    private String personality;

    private String speakingStyleDefault;

    private String mirrorIntensity;

    private String mirrorInstruction;

    private String welcomeMessage;

    private Boolean memoryAutoLearn;

    private Integer memoryLearnInterval;

    private Integer groupMemoryLearnInterval;

    private List<String> styleLearnExclusions;

    private String styleLearnCustomExclusions;

    private String triggerMode;

    private Boolean coverAllGroups;

    private Boolean allowAiOpinion;

    private Boolean replyToBotEnabled;

    private Boolean autoSummaryEnabled;

    private String replyStyleMode;

    /** 0 表示无限制 */
    private Integer groupCooldownSeconds;

    /** 0 表示无限制 */
    private Integer groupWindowMaxReplies;

    private Boolean quietHoursEnabled;

    private String quietHoursStart;

    private String quietHoursEnd;

    /** 触发回复后自动监听后续群消息条数（0=关闭，范围 0~20） */
    private Integer followupListenMessages;

    /** 回复后监听窗口最长有效秒数（默认 180 秒，范围 30~1800） */
    private Integer followupListenTtlSeconds;
}
