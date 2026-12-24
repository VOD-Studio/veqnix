package com.lxq.cloud.module.game.werewolf.engine;

/**
 * 引擎审计条目（服务层落 game_werewolf_move；seat=-1 为系统动作）。
 *
 * <p>detailJson 可能含机密（查验结果/击杀目标/投票指向），门户时间线按查看者身份脱敏——
 * 脱敏规则在服务层 {@code roomMoves}，引擎只负责如实记录。
 *
 * @param seat 动作座位
 * @param action 动作名（START/GUARD/WOLF_KILL/WOLF_CHAT/SEER/WITCH_SAVE/WITCH_POISON/WITCH_SKIP/
 *               DAWN/SPEECH/VOTE/EXILE/EXILE_TIE/HUNT/SETTLE）
 * @param detailJson 行为摘要 JSON
 * @param auto 是否自动动作（超时代打/机器人）
 * @author lxq
 */
public record WerewolfAudit(int seat, String action, String detailJson, boolean auto)
{
}
