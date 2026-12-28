package com.lxq.cloud.module.im.bot.dto;

import lombok.Data;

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
}
