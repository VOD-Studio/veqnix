package com.lxq.cloud.module.im.bot.dto;

import lombok.Data;

@Data
public class UpdateBotGroupMemoryRequest
{
    private String groupSummary;

    private String groupRules;

    private String keyFacts;

    private String memoryTags;

    private Boolean manualLocked;
}
