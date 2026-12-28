package com.lxq.cloud.module.im.bot.dto;

import lombok.Data;

/**
 * 实时触发规则模拟测试请求（不发送真实群消息、不写日志）。
 */
@Data
public class SimulateTriggerRequest
{
    private String message;

    private Long groupId;

    private Boolean mentioned;

    private Boolean replyToBot;

    /** 可选覆盖当前页面尚未保存的策略预览 */
    private String triggerMode;

    private Boolean allowAiOpinion;

    private Boolean autoSummaryEnabled;

    private Integer groupCooldownSeconds;

    private Integer groupWindowMaxReplies;
}
