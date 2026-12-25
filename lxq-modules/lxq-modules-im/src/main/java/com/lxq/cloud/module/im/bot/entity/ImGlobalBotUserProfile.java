package com.lxq.cloud.module.im.bot.entity;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 全局机器人记忆的全站用户性格与说话风格档案。
 */
@Data
@TableName("im_global_bot_user_profile")
public class ImGlobalBotUserProfile
{
    @TableId
    private Long userId;

    private String personalitySummary;

    private String speakingStyle;

    private String styleTags;

    private String mirrorPrompt;

    private String sampleUtterances;

    private Integer messageCount;

    private Integer pendingSamples;

    private Boolean manualLocked;

    private LocalDateTime lastInteractedAt;

    private LocalDateTime lastAnalyzedAt;

    private Long updatedBy;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
