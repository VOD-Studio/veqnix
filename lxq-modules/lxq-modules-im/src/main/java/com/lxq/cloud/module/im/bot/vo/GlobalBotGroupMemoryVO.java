package com.lxq.cloud.module.im.bot.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 后台管理端群聊长期记忆视图（群定位、群规注意事项与关键信息）。
 */
@Data
public class GlobalBotGroupMemoryVO
{
    private Long groupId;

    private String groupName;

    private String groupAvatar;

    private Integer memberCount;

    private String announcement;

    private String groupSummary;

    private String groupRules;

    private String keyFacts;

    private String memoryTags;

    /** 数据库 JSON 原始字段（序列化给前端时由 sampleList 呈现） */
    private String sampleMessages;

    private List<String> sampleList;

    private Integer messageCount;

    private Integer pendingSamples;

    private Boolean manualLocked;

    private Boolean memorized;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime lastInteractedAt;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime lastAnalyzedAt;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime updateTime;
}
