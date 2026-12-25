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
}
