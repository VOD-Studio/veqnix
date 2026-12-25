package com.lxq.cloud.module.im.bot.dto;

import lombok.Data;

@Data
public class UpdateBotUserProfileRequest
{
    private String personalitySummary;

    private String speakingStyle;

    private String styleTags;

    private String mirrorPrompt;

    private Boolean manualLocked;
}
