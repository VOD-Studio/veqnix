package com.lxq.cloud.module.game.dto;

import lombok.Data;

/**
 * 狼人杀 WS 动作帧载荷（werewolf_action）。客户端只发意图，合法性由引擎权威校验。
 *
 * @author lxq
 */
@Data
public class WsWerewolfActionRequest
{
    private Long roomId;

    /** GUARD/WOLF_KILL/WOLF_CHAT/SEER_CHECK/SEER_SKIP/WITCH_SAVE/WITCH_POISON/WITCH_SKIP/
     *  SPEECH_DONE/VOTE/VOTE_ABSTAIN/HUNTER_SHOT/HUNTER_SKIP */
    private String action;

    /** 目标座位（守护/袭击/查验/毒杀/投票/开枪；空守/空刀/跳过传 null） */
    private Integer target;

    /** 发言内容（SPEECH_DONE 公开发言 / WOLF_CHAT 狼频道私聊，≤200 字） */
    private String text;
}
