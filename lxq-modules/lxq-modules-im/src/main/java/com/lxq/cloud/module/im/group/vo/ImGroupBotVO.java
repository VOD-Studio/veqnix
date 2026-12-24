package com.lxq.cloud.module.im.group.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 群聊虚拟 AI 机器人配置视图。
 */
@Data
public class ImGroupBotVO
{
    private Long groupId;

    private Long botUserId;

    private Boolean enabled;

    private String botName;

    private String botAvatar;

    private Boolean canEdit;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss.SSS")
    private LocalDateTime updateTime;
}
