package com.lxq.cloud.module.im.bot.vo;

import lombok.Data;

import java.util.List;

/**
 * 模拟触发判断结果视图（干跑解释，不发群消息、不写日志）。
 */
@Data
public class GlobalBotSimulateResultVO
{
    private boolean shouldReply;

    /** mention / reply_to_bot / ai_proactive / risk_alert / silent */
    private String triggerType;

    private String verdictLabel;

    private int confidence;

    private List<String> matchedKeywords;

    private List<String> matchedGroups;

    private boolean rateLimitPassed;

    private String rateLimitNote;

    private String reason;

    private String predictedReply;
}
