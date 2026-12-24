package com.lxq.cloud.module.game.mahjong.engine;

/**
 * 引擎审计条目（服务层落 game_mahjong_move；seat=-1 为系统动作）。
 *
 * @param seat 动作座位
 * @param action 动作名（START/DRAW/DISCARD/PENG/GANG/PASS/HU/DRAW_GAME/SETTLE）
 * @param detailJson 行为摘要 JSON（进行中含摸牌内容——仅后台审计与本人可见，门户时间线脱敏）
 * @param auto 是否自动动作（超时系统代跑/机器人）
 * @author lxq
 */
public record MahjongAudit(int seat, String action, String detailJson, boolean auto)
{
}
