package com.lxq.cloud.module.game.werewolf.engine;

import java.util.List;

/**
 * 开局产物：新状态 + 首批审计行（START；服务层先 commitState 固化再 insertAudits）。
 *
 * @param state 新对局状态（首个待动作座位=守卫，缺守卫则狼步）
 * @param audits 审计行
 * @author lxq
 */
public record WerewolfStart(WerewolfGameState state, List<WerewolfAudit> audits)
{
}
