package com.lxq.cloud.module.im.bot.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 全局机器人实际回复与管理员配置变更日志（不记录未触发的静默消息）。
 */
@Data
@TableName("im_global_bot_reply_log")
public class ImGlobalBotReplyLog
{
    @TableId(type = IdType.AUTO)
    private Long id;

    /** reply / config */
    private String logType;

    private Long groupId;

    private String groupName;

    /** mention / reply_to_bot / ai_proactive / risk_alert / config_update */
    private String triggerType;

    private String matchedKeywords;

    private String triggerExcerpt;

    private String replyExcerpt;

    private Long operatorId;

    private String operatorName;

    /** helpful / unwanted / "" */
    private String feedback;

    private LocalDateTime createTime;
}
