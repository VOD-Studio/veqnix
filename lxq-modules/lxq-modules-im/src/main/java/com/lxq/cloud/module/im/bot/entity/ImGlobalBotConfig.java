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

    /** 触发回复后自动监听后续群消息条数（0 表示关闭，范围 0~20） */
    private Integer followupListenMessages;

    /** 回复后监听窗口最长有效秒数（默认 180 秒，范围 30~1800） */
    private Integer followupListenTtlSeconds;

    /** 群记忆每累积 N 条有效群消息自动提炼一次（范围 3~100） */
    private Integer groupMemoryLearnInterval;

    /** 全局排除学习的用户行为编码 JSON 数组（默认 ["short_reply"]） */
    private String styleLearnExclusions;

    /** 全局自定义排除学习的用户行为补充说明 */
    private String styleLearnCustomExclusions;

    private Long updatedBy;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
