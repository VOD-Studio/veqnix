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

    /** 统一全局机器人的真实系统用户ID（可供前端跳转 1v1 私聊与资料卡）。 */
    private Long globalBotUserId;

    private Boolean enabled;

    private String botName;

    private String botAvatar;

    private String signature;

    private Boolean canEdit;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss.SSS")
    private LocalDateTime updateTime;
}
