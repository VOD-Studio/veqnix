package com.lxq.cloud.module.game.werewolf.engine;

import com.lxq.cloud.module.game.werewolf.enums.WerewolfActionType;

/**
 * 玩家动作（客户端只发意图；合法性由引擎权威校验）。
 *
 * @param type 动作类型
 * @param target 目标座位（守护/击杀/查验/毒药/投票/开枪；空守/空刀/弃枪传 null）
 * @param text 发言内容（SPEECH_DONE 公开发言 / WOLF_CHAT 狼频道私聊，≤200 字）
 * @author lxq
 */
public record WerewolfAction(WerewolfActionType type, Integer target, String text)
{
    public static WerewolfAction guard(Integer target)
    {
        return new WerewolfAction(WerewolfActionType.GUARD, target, null);
    }

    public static WerewolfAction wolfKill(Integer target)
    {
        return new WerewolfAction(WerewolfActionType.WOLF_KILL, target, null);
    }

    public static WerewolfAction wolfChat(String text)
    {
        return new WerewolfAction(WerewolfActionType.WOLF_CHAT, null, text);
    }

    public static WerewolfAction seerCheck(int target)
    {
        return new WerewolfAction(WerewolfActionType.SEER_CHECK, target, null);
    }

    public static WerewolfAction seerSkip()
    {
        return new WerewolfAction(WerewolfActionType.SEER_SKIP, null, null);
    }

    public static WerewolfAction witchSave()
    {
        return new WerewolfAction(WerewolfActionType.WITCH_SAVE, null, null);
    }

    public static WerewolfAction witchPoison(int target)
    {
        return new WerewolfAction(WerewolfActionType.WITCH_POISON, target, null);
    }

    public static WerewolfAction witchSkip()
    {
        return new WerewolfAction(WerewolfActionType.WITCH_SKIP, null, null);
    }

    public static WerewolfAction speechDone(String text)
    {
        return new WerewolfAction(WerewolfActionType.SPEECH_DONE, null, text);
    }

    public static WerewolfAction vote(int target)
    {
        return new WerewolfAction(WerewolfActionType.VOTE, target, null);
    }

    public static WerewolfAction voteAbstain()
    {
        return new WerewolfAction(WerewolfActionType.VOTE_ABSTAIN, null, null);
    }

    public static WerewolfAction hunterShot(int target)
    {
        return new WerewolfAction(WerewolfActionType.HUNTER_SHOT, target, null);
    }

    public static WerewolfAction hunterSkip()
    {
        return new WerewolfAction(WerewolfActionType.HUNTER_SKIP, null, null);
    }
}
