package com.lxq.cloud.module.game.vo;

import lombok.Data;

/**
 * 一步落子的完整结果（service 返回给 REST/WS 入口，由入口触发推送）。
 *
 * @author lxq
 */
@Data
public class GameMoveOutcomeVO
{
    /** 落子确认（move.made 帧体；REST 响应也用它） */
    private GameMoveMadeVO made;

    /** 终局信息（未终局为 null；非 null 时同时推 game.over） */
    private GameOverVO over;
}
