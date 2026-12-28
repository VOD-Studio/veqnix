package com.lxq.cloud.module.im.bot.entity;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 全局机器人群聊长期记忆档案（按 group_id 严格隔离：群定位、群规与注意事项、关键信息）。
 */
@Data
@TableName("im_global_bot_group_memory")
public class ImGlobalBotGroupMemory
{
    @TableId
    private Long groupId;

    private String groupSummary;

    private String groupRules;

    private String keyFacts;

    private String memoryTags;

    private String sampleMessages;

    private Integer messageCount;

    private Integer pendingSamples;

    private Boolean manualLocked;

    private LocalDateTime lastInteractedAt;

    private LocalDateTime lastAnalyzedAt;

    private Long updatedBy;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
