package com.lxq.cloud.module.im.bot.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 关键词分组视图对象。
 */
@Data
public class GlobalBotKeywordGroupVO
{
    private Long id;

    private String groupCode;

    private String groupName;

    private String responsePolicy;

    private List<String> keywords;

    private boolean enabled;

    private int sortOrder;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime updateTime;
}
