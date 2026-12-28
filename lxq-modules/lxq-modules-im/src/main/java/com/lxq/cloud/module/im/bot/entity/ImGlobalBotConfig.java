package com.lxq.cloud.module.im.bot.entity;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 全站全局机器人核心配置（单行表 id = 1）。
 */
@Data
@TableName("im_global_bot_config")
public class ImGlobalBotConfig
{
    @TableId
    private Integer id;

    private Long botUserId;

    private String botName;

    private String botAvatar;

    private String signature;

    private String personaPrompt;

    private String personality;

    private String speakingStyleDefault;

    /** off / light / medium / high */
    private String mirrorIntensity;

    private String mirrorInstruction;

    private String welcomeMessage;

    private Boolean memoryAutoLearn;

    private Integer memoryLearnInterval;

    /** explicit / ai_proactive / active */
    private String triggerMode;

    private Boolean coverAllGroups;

    private Boolean allowAiOpinion;

    private Boolean replyToBotEnabled;

    private Boolean autoSummaryEnabled;

    /** adaptive / concise / detailed */
    private String replyStyleMode;

    /** 0 表示无限制 */
    private Integer groupCooldownSeconds;

    /** 0 表示无限制 */
    private Integer groupWindowMaxReplies;

    private Boolean quietHoursEnabled;

    private String quietHoursStart;

    private String quietHoursEnd;

    private Long updatedBy;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
