package com.lxq.cloud.module.game.dto;

import lombok.Data;

/**
 * 狼人杀动作请求（REST 备用通道；WS werewolf_action 帧同构）。客户端只发意图，合法性由引擎权威校验。
 *
 * @author lxq
 */
@Data
public class WerewolfActionRequest
{
    /** GUARD/WOLF_KILL/WOLF_CHAT/SEER_CHECK/SEER_SKIP/WITCH_SAVE/WITCH_POISON/WITCH_SKIP/
     *  SPEECH_DONE/VOTE/VOTE_ABSTAIN/HUNTER_SHOT/HUNTER_SKIP */
    private String action;

    /** 目标座位（空守/空刀/跳过传 null） */
    private Integer target;

    /** 发言内容（≤200 字） */
    private String text;
}
