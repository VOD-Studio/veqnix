package com.lxq.cloud.module.game.rule;

/**
 * 最小落子元组（重放棋盘用，与持久化实体解耦）。
 *
 * @param x 横坐标
 * @param y 纵坐标
 * @param color 棋子颜色（1 黑 2 白）
 * @author lxq
 */
public record SimpleMove(int x, int y, int color)
{
}
