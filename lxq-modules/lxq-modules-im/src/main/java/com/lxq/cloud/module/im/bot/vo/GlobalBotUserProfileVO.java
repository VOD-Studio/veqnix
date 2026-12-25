package com.lxq.cloud.module.im.bot.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 后台管理端用户性格与说话风格档案视图。
 */
@Data
public class GlobalBotUserProfileVO
{
    private Long userId;

    private String userName;

    private String nickName;

    private String avatar;

    private String personalitySummary;

    private String speakingStyle;

    private String styleTags;

    private String mirrorPrompt;

    /** 数据库 JSON 原始字段（序列化给前端时由 sampleList 呈现，避免重复膨胀） */
    private String sampleUtterances;

    private List<String> sampleList;

    private Integer messageCount;

    private Integer pendingSamples;

    private Boolean manualLocked;

    private Boolean profiled;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime lastInteractedAt;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime lastAnalyzedAt;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime updateTime;
}
