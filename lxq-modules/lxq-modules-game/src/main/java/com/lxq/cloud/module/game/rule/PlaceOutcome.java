package com.lxq.cloud.module.game.rule;

/**
 * 一步落子的执行结果。
 *
 * @param boardJson 落子后的新棋盘
 * @param win 落子方是否获胜（五连等）
 * @param draw 是否满盘平局
 * @author lxq
 */
public record PlaceOutcome(String boardJson, boolean win, boolean draw)
{
}
