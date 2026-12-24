package com.lxq.cloud.module.game.nms.engine;

import com.lxq.cloud.module.game.nms.card.NmsCard;
import com.lxq.cloud.module.game.nms.card.NmsCardRegistry;
import com.lxq.cloud.module.game.nms.enums.NmsAskKind;
import com.lxq.cloud.module.game.nms.enums.NmsRole;

import java.util.ArrayList;
import java.util.List;

/**
 * 牛马杀机器人决策脑（纯静态、无 Spring 依赖；简单/普通/困难三档评分噪声递减）。
 *
 * <p>决策输入 = 公开信息 + 自己私有信息（身份/手牌/体力/距离/出局身份），
 * 引擎不向机器人泄露他人隐藏身份——决策结果仍走与真人同构的 engine.act/reply 入口。
 *
 * @author lxq
 */
public final class NmsBotBrain
{
    /** 老板主动消费的公账门槛（元）：公账高于此值才花钱，避免把自己花破产 */
    private static final int BOSS_SPEND_FLOOR = 3000;

    private NmsBotBrain()
    {
    }

    /** 决策入口：待应答走 reply，出牌阶段走 play 动作 */
    public static boolean isReplyTurn(NmsGameState s, int seat)
    {
        return s.getAsk() != null && s.getAsk().getSeat() == seat;
    }

    public static NmsEngine.NmsReplyReq decideReply(NmsGameState s, int seat)
    {
        NmsPlayerState me = NmsSupport.player(s, seat);
        NmsAskKind kind = NmsAskKind.valueOf(s.getAsk().getKind());
        switch (kind)
        {
            case DISCARD -> {
                int need = NmsSupport.ctxSeat(s.getAsk().getCtx(), "need", 0);
                if (me.getHand().size() < need)
                {
                    return decline();
                }
                List<Long> uids = me.getHand().subList(0, need).stream().map(NmsCard::uid).toList();
                return new NmsEngine.NmsReplyReq("yes", uids, null, null, null);
            }
            case DODGE -> {
                NmsCard wusuo = firstOf(me, NmsCardRegistry.WU_SUO);
                return wusuo == null ? decline() : yes(wusuo.uid());
            }
            case RESCUE -> {
                int dying = askSeat(s, "dying", -1);
                boolean self = dying == seat;
                boolean bossDying = dying == s.getBossSeat() && me.getRole() == NmsRole.LOYAL_STAFF;
                boolean tryRescue = self || bossDying
                        || roll(s, me.getRole() == NmsRole.BOSS ? 70 : 30 + noiseOf(me) / 2);
                if (!tryRescue)
                {
                    return decline();
                }
                if (me.hasSkill(NmsSkillRegistry.TUAN_DUI) && me.getHand().size() >= 2
                        && firstOf(me, NmsCardRegistry.QING_JIA) == null && !self)
                {
                    List<Long> two = me.getHand().subList(0, 2).stream().map(NmsCard::uid).toList();
                    return new NmsEngine.NmsReplyReq("yes", two, null, NmsSkillRegistry.TUAN_DUI, null);
                }
                NmsCard qingjia = firstOf(me, NmsCardRegistry.QING_JIA);
                return qingjia == null ? decline()
                        : new NmsEngine.NmsReplyReq("yes", List.of(qingjia.uid()), null, null, null);
            }
            case SHIELD -> {
                if (me.getHand().size() <= 2 || !me.hasArmor(NmsCardRegistry.MO_YU_HU_DUN))
                {
                    return decline();
                }
                return yes(me.getHand().get(0).uid());
            }
            case RETALIATE -> {
                if (me.getHp() <= 2 || me.getHand().isEmpty() || !roll(s, 40 + noiseOf(me) / 2))
                {
                    return decline();
                }
                return yes(me.getHand().get(0).uid());
            }
            case PIERCE -> {
                if (me.getHand().size() <= 2)
                {
                    return decline();
                }
                return yes(me.getHand().get(0).uid());
            }
            case COUNTER -> {
                NmsCard counter = firstOf(me, NmsCardRegistry.YI_DU_BU_HUI);
                if (counter == null || !roll(s, 35 + noiseOf(me) / 2))
                {
                    return decline();
                }
                return yes(counter.uid());
            }
            case OKR_CHAIN -> {
                NmsCard attack = firstOf(me, NmsCardRegistry.SHANG_QIANG);
                if (attack == null)
                {
                    return decline();
                }
                int tgt = askSeat(s, "tgt", -1);
                return new NmsEngine.NmsReplyReq("yes", List.of(attack.uid()), tgt, null, null);
            }
            case ALIGN_PICK -> {
                NmsCard best = me.getHand().stream()
                        .reduce((a, b) -> a.rank() >= b.rank() ? a : b).orElse(null);
                return best == null ? decline() : yes(best.uid());
            }
            case BORROW_BLADE -> {
                NmsCard attack = firstOf(me, NmsCardRegistry.SHANG_QIANG);
                int victim = askSeat(s, "victim", -1);
                if (attack != null && victim >= 0 && NmsSupport.inAttackRange(s, seat, victim)
                        && roll(s, 50 + noiseOf(me) / 2))
                {
                    return yes(attack.uid());
                }
                return decline();
            }
            case TRADE_ANSWER -> {
                int money = askAmount(s, "money", 0);
                return money <= 800 && roll(s, 50) ? yesNoArg() : decline();
            }
            case BORROW_ANSWER -> {
                int amount = askAmount(s, "amount", 0);
                return me.getMoney() >= amount + 1500 && roll(s, 45 + noiseOf(me) / 2)
                        ? yesNoArg() : decline();
            }
            case BOSS_TIE -> {
                List<Integer> tied = NmsSupport.ctxSeatList(s.getAsk().getCtx(),
                        "high".equals(NmsSupport.ctxStr(s.getAsk().getCtx(), "stage", "high"))
                                ? "highTied" : "lowTied");
                return tied.isEmpty() ? decline()
                        : new NmsEngine.NmsReplyReq("yes", null, tied.get(0), null, null);
            }
            case BOSS_FINE -> {
                List<Integer> candidates = NmsSupport.alivePlayers(s).stream()
                        .map(NmsPlayerState::getSeat).filter(item -> item != seat).toList();
                if (candidates.isEmpty() || !roll(s, 45))
                {
                    return decline();
                }
                return new NmsEngine.NmsReplyReq("yes", null,
                        candidates.get(s.getRandom().nextInt(candidates.size())), null, null);
            }
            default -> {
                return decline();
            }
        }
    }

    /** 出牌阶段决策（一次一个动作；无牌可打则结束回合） */
    public static NmsEngine.NmsActionReq decidePlay(NmsGameState s, int seat)
    {
        NmsPlayerState me = NmsSupport.player(s, seat);
        int noise = noiseOf(me);
        // 1. 濒血自救回血
        if (me.getHp() <= 2)
        {
            NmsCard heal = firstOf(me, NmsCardRegistry.MO_YU, NmsCardRegistry.QING_JIA);
            if (heal != null && me.getHp() < me.getMaxHp())
            {
                return action("play_card", heal.uid(), null, null);
            }
        }
        // 2. 装备武器（范围提升优先）
        NmsCard weapon = firstOf(me, NmsCardRegistry.DING_DING, NmsCardRegistry.QIYE_WEI_XIN,
                NmsCardRegistry.FEI_SHU, NmsCardRegistry.ZHOU_BAO, NmsCardRegistry.OKR,
                NmsCardRegistry.KPI, NmsCardRegistry.JIU_9_6, NmsCardRegistry.JING_YE_XIE_YI);
        if (weapon != null && (me.getWeapon() == null
                || NmsCardRegistry.def(weapon.code()).range() > NmsSupport.attackRange(me)))
        {
            return action("play_card", weapon.uid(), null, null);
        }
        // 3. 装备防具/坐骑
        NmsCard armor = firstOf(me, NmsCardRegistry.GONG_WEI_GE_BAN, NmsCardRegistry.MO_YU_HU_DUN,
                NmsCardRegistry.LI_ZHI_ZHENG_MING);
        if (armor != null && me.getArmor() == null)
        {
            return action("play_card", armor.uid(), null, null);
        }
        NmsCard horse = firstOf(me, NmsCardRegistry.BBA, NmsCardRegistry.DI_TIE);
        if (horse != null && (me.getHorseDef() == null || me.getHorseAtk() == null))
        {
            return action("play_card", horse.uid(), null, null);
        }
        // 4. 画大饼摸 2
        NmsCard draw2 = firstOf(me, NmsCardRegistry.HUA_DA_BING);
        if (draw2 != null && roll(s, 40 + noise / 3))
        {
            return action("play_card", draw2.uid(), null, null);
        }
        // 5. 攻击
        NmsCard attack = firstOf(me, NmsCardRegistry.SHANG_QIANG);
        if (attack != null && me.getUpperUsed() < 1 && !me.isForbidAttack())
        {
            Integer target = pickAttackTarget(s, me);
            if (target != null)
            {
                return new NmsEngine.NmsActionReq("play_card", List.of(attack.uid()), target, null, null, null, null);
            }
        }
        // 6. 甩锅/抢功
        NmsCard trash = firstOf(me, NmsCardRegistry.SHUAI_GUO);
        if (trash != null && roll(s, 25 + noise / 2))
        {
            Integer target = pickDismantleTarget(s, me);
            if (target != null)
            {
                return new NmsEngine.NmsActionReq("play_card", List.of(trash.uid()), target, null, null, null, null);
            }
        }
        NmsCard steal = firstOf(me, NmsCardRegistry.QIANG_GONG);
        if (steal != null && roll(s, 20 + noise / 2))
        {
            for (NmsPlayerState p : NmsSupport.alivePlayers(s))
            {
                if (p.getSeat() != me.getSeat() && (me.hasSkill(NmsSkillRegistry.YUE_JI)
                        || NmsSupport.distance(s, seat, p.getSeat()) <= 1)
                        && p.getHand().size() + countEquips(p) > 0)
                {
                    return new NmsEngine.NmsActionReq("play_card", List.of(steal.uid()), p.getSeat(),
                            null, null, null, null);
                }
            }
        }
        // 6.5 老板消费（2026-09-17 平衡性：AI 老板不花钱会让公账只进不出、"掏空公账"胜利线失效）
        //     公账充裕时主动把钱花出去：先消费摸牌，再给员工发【股权激励】（真人老板同样有这些按钮）
        if (me.isBoss() && s.getCompanyMoney() >= BOSS_SPEND_FLOOR)
        {
            if (me.getBuyDrawUsed() < 1)
            {
                return NmsEngine.NmsActionReq.of("buy_draw");
            }
            if (canUseSkill(me, NmsSkillRegistry.GU_QUAN))
            {
                // 规则："令一名存活玩家摸 2 张"——引擎禁止指定自己，随机选一名其他存活玩家
                List<Integer> others = NmsSupport.alivePlayers(s).stream()
                        .map(NmsPlayerState::getSeat).filter(other -> other != me.getSeat()).toList();
                if (!others.isEmpty())
                {
                    return new NmsEngine.NmsActionReq("use_skill", null,
                            others.get(s.getRandom().nextInt(others.size())), null,
                            NmsSkillRegistry.GU_QUAN, null, null);
                }
            }
        }
        // 7. 负债自救：变卖装备
        if (me.isInDebt() && me.getMoney() < 0)
        {
            String slot = firstEquipSlot(me);
            if (slot != null)
            {
                return new NmsEngine.NmsActionReq("sell_equip", null, null, null, null, slot, null);
            }
            return NmsEngine.NmsActionReq.of("end");
        }
        // 8. 结束回合
        return NmsEngine.NmsActionReq.of("end");
    }

    // ==================== 内部工具 ====================

    private static Integer pickAttackTarget(NmsGameState s, NmsPlayerState me)
    {
        List<Integer> candidates = new ArrayList<>();
        for (NmsPlayerState p : NmsSupport.alivePlayers(s))
        {
            if (p.getSeat() == me.getSeat() || p.isImmuneTargets()
                    || !NmsSupport.inAttackRange(s, me.getSeat(), p.getSeat()))
            {
                continue;
            }
            candidates.add(p.getSeat());
        }
        if (candidates.isEmpty())
        {
            return null;
        }
        if (!me.isBoss())
        {
            NmsPlayerState boss = NmsSupport.player(s, s.getBossSeat());
            if (boss.isAlive() && candidates.contains(boss.getSeat()) && roll(s, 45 + noiseOf(me) / 2))
            {
                return boss.getSeat();
            }
        }
        return candidates.get(s.getRandom().nextInt(candidates.size()));
    }

    private static Integer pickDismantleTarget(NmsGameState s, NmsPlayerState me)
    {
        List<Integer> candidates = new ArrayList<>();
        for (NmsPlayerState p : NmsSupport.alivePlayers(s))
        {
            if (p.getSeat() == me.getSeat())
            {
                continue;
            }
            if (p.getHand().size() + p.getJudgeArea().size() + countEquips(p) > 0)
            {
                candidates.add(p.getSeat());
            }
        }
        return candidates.isEmpty() ? null : candidates.get(s.getRandom().nextInt(candidates.size()));
    }

    /** 技能预算是否仍有余额（与引擎 skillBudgetLeft 同口径） */
    private static boolean canUseSkill(NmsPlayerState me, String code)
    {
        NmsSkillState state = me.skill(code);
        if (state == null)
        {
            return false;
        }
        int budget = NmsSkillRegistry.def(code).budget();
        if (budget == 0)
        {
            return true;
        }
        if (budget < 0)
        {
            return state.getUsedThisRound() < 1;
        }
        return state.getUsedThisGame() < budget;
    }

    private static NmsCard firstOf(NmsPlayerState p, String... codes)
    {
        for (String code : codes)
        {
            for (NmsCard card : p.getHand())
            {
                if (card.code().equals(code))
                {
                    return card;
                }
            }
        }
        return null;
    }

    private static int countEquips(NmsPlayerState p)
    {
        int count = 0;
        for (NmsCard card : new NmsCard[]{p.getWeapon(), p.getArmor(), p.getHorseDef(), p.getHorseAtk()})
        {
            if (card != null)
            {
                count++;
            }
        }
        return count;
    }

    private static String firstEquipSlot(NmsPlayerState p)
    {
        if (p.getHorseAtk() != null)
        {
            return "HORSE_ATK";
        }
        if (p.getHorseDef() != null)
        {
            return "HORSE_DEF";
        }
        if (p.getWeapon() != null)
        {
            return "WEAPON";
        }
        if (p.getArmor() != null)
        {
            return "ARMOR";
        }
        return null;
    }

    private static int askSeat(NmsGameState s, String field, int fallback)
    {
        return NmsSupport.ctxSeat(s.getAsk().getCtx(), field, fallback);
    }

    private static int askAmount(NmsGameState s, String field, int fallback)
    {
        return NmsSupport.ctxSeat(s.getAsk().getCtx(), field, fallback);
    }

    /** 难度噪声：SIMPLE 抖动大（阈值打折），HARD 最稳定 */
    private static int noiseOf(NmsPlayerState me)
    {
        return switch (me.getBotLevel() == null ? "NORMAL" : me.getBotLevel())
        {
            case "SIMPLE" -> 20;
            case "HARD" -> 90;
            default -> 55;
        };
    }

    private static boolean roll(NmsGameState s, int percent)
    {
        return s.getRandom().nextInt(100) < percent;
    }

    private static NmsEngine.NmsReplyReq yes(Long... uids)
    {
        return new NmsEngine.NmsReplyReq("yes", List.of(uids), null, null, null);
    }

    private static NmsEngine.NmsReplyReq yesNoArg()
    {
        return new NmsEngine.NmsReplyReq("yes", null, null, null, null);
    }

    private static NmsEngine.NmsReplyReq decline()
    {
        return NmsEngine.NmsReplyReq.decline();
    }

    private static NmsEngine.NmsActionReq action(String action, Long uid, Integer target, String slot)
    {
        return new NmsEngine.NmsActionReq(action, uid == null ? null : List.of(uid), target, null, null,
                slot, null);
    }
}
