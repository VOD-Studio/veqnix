package com.lxq.cloud.module.im.bot.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 实际回复与配置变更日志视图对象。
 */
@Data
public class GlobalBotLogVO
{
    private Long id;

    private String logType;

    private Long groupId;

    private String groupName;

    private String triggerType;

    private String matchedKeywords;

    private String triggerExcerpt;

    private String replyExcerpt;

    private Long operatorId;

    private String operatorName;

    private String feedback;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime createTime;
}
