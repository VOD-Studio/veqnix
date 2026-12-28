package com.lxq.cloud.module.im.bot.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 群级例外配置 / 候选群列表视图对象。
 */
@Data
public class GlobalBotGroupOverrideVO
{
    private Long groupId;

    private String groupName;

    private int memberCount;

    /** disabled / explicit_only */
    private String overrideMode;

    private String remark;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime updateTime;
}
