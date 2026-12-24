package com.lxq.cloud.module.game.werewolf.enums;

/**
 * 玩家动作类型（客户端只发意图；合法性由引擎权威校验）。
 *
 * @author lxq
 */
public enum WerewolfActionType
{
    /** 守卫守护（target=座位，null=今夜不守；不得与昨晚相同） */
    GUARD,

    /** 狼人锁定击杀目标（target=座位，null=明确空刀；任一存活狼人可出，锁定即结束狼人步） */
    WOLF_KILL,

    /** 狼频道私聊（仅 WOLF 阶段，text≤200；不入公开日志，仅狼人可见） */
    WOLF_CHAT,

    /** 预言家查验（target 必填，不能验自己） */
    SEER_CHECK,

    /** 预言家跳过查验（自愿或超时） */
    SEER_SKIP,

    /** 女巫使用解药（仅当解药未用且今夜确有被杀者；自救受 rule.witchSelfSave 约束） */
    WITCH_SAVE,

    /** 女巫使用毒药（target 必填；同一晚已用解药则拒绝） */
    WITCH_POISON,

    /** 女巫今夜不用药 */
    WITCH_SKIP,

    /** 结束自己的发言（text 可选，≤200，公开发言内容） */
    SPEECH_DONE,

    /** 投票放逐（target 必填） */
    VOTE,

    /** 弃票 */
    VOTE_ABSTAIN,

    /** 猎人开枪（target 必填；仅 SHOT 阶段） */
    HUNTER_SHOT,

    /** 猎人放弃开枪 */
    HUNTER_SKIP
}
