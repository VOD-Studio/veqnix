package com.lxq.cloud.module.game.werewolf.engine;

import com.lxq.cloud.module.game.werewolf.enums.WerewolfActionType;
import com.lxq.cloud.module.game.werewolf.enums.WerewolfCamp;
import com.lxq.cloud.module.game.werewolf.enums.WerewolfPhase;
import com.lxq.cloud.module.game.werewolf.enums.WerewolfRole;
import com.lxq.common.core.exception.ServiceException;
import org.junit.jupiter.api.Test;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 狼人杀引擎单测：开局发牌/夜晚四步/守卫连守/女巫一瓶/猎人枪权/平票/胜负/机器人整局。
 *
 * @author lxq
 */
class WerewolfEngineTest
{
    private static WerewolfSeatInit seat(long id, boolean bot)
    {
        return new WerewolfSeatInit(id, bot, bot ? "AI·测试" + id : "玩家" + id);
    }

    /** 固定板子：6 人 2狼 预 女 2民（无守卫/猎人） */
    private static WerewolfRuleConfig rule6()
    {
        return WerewolfRuleConfig.preset(6);
    }

    private static WerewolfGameState newGame(int count)
    {
        WerewolfRuleConfig rule = WerewolfRuleConfig.preset(count);
        List<WerewolfSeatInit> seats = new ArrayList<>();
        for (long id = 1; id <= count; id++)
        {
            seats.add(seat(id, false));
        }
        return WerewolfEngine.newGame(1L, seats, rule, new SecureRandom()).state();
    }

    private static int seatOfRole(WerewolfGameState s, WerewolfRole role)
    {
        Integer seat = s.getAliveSeatOfRole(role);
        assertNotNull(seat, () -> "板子里应有 " + role);
        return seat;
    }

    private static List<Integer> wolfSeats(WerewolfGameState s)
    {
        return s.getAliveWolfSeats();
    }

    // ---------------------------------------------------------------- 开局

    @Test
    void dealShouldConserveRolesAndHideNothingInAudits()
    {
        WerewolfStart start = WerewolfEngine.newGame(1L,
                List.of(seat(1, false), seat(2, false), seat(3, false), seat(4, false),
                        seat(5, false), seat(6, false)), rule6(), new SecureRandom());
        WerewolfGameState s = start.state();
        long wolves = s.getPlayers().stream().filter(p -> p.getRole() == WerewolfRole.WEREWOLF).count();
        long seer = s.getPlayers().stream().filter(p -> p.getRole() == WerewolfRole.SEER).count();
        long witch = s.getPlayers().stream().filter(p -> p.getRole() == WerewolfRole.WITCH).count();
        long villager = s.getPlayers().stream().filter(p -> p.getRole() == WerewolfRole.VILLAGER).count();
        assertEquals(2, wolves);
        assertEquals(1, seer);
        assertEquals(1, witch);
        assertEquals(2, villager);
        // 审计不泄身份：START 行 detail 只有板子构成
        for (WerewolfAudit audit : start.audits())
        {
            assertFalse(audit.detailJson().contains("\"role\""));
            assertFalse(audit.detailJson().contains("SEER"));
        }
        // 开局即第一夜：无守卫板子直接狼步
        assertEquals(WerewolfPhase.WOLF, s.getPhase());
        assertEquals(1, s.getDayNo());
    }

    @Test
    void seatCountMustMatchRule()
    {
        List<WerewolfSeatInit> seats = List.of(seat(1, false), seat(2, false), seat(3, false));
        assertThrows(ServiceException.class,
                () -> WerewolfEngine.newGame(1L, seats, rule6(), new SecureRandom()));
    }

    // ---------------------------------------------------------------- 夜晚

    @Test
    void wolfCannotKillWolfMateOrDeadPlayer()
    {
        WerewolfGameState s = newGame(9);
        int wolf = wolfSeats(s).get(0);
        int mate = wolfSeats(s).get(1);
        assertThrows(ServiceException.class, () -> WerewolfEngine.act(s, wolf, WerewolfAction.wolfKill(mate)));
        // 选平民作受害者,避免误杀预言家后无验可验
        int victim = s.getPlayers().stream()
                .filter(p -> p.isAlive() && p.getRole() == WerewolfRole.VILLAGER)
                .findFirst().orElseThrow().getSeatNo();
        WerewolfEngine.act(s, wolf, WerewolfAction.wolfKill(victim));
        // 已进预言家步,目标出局后不能再被选
        s.player(victim).setAlive(false);
        Integer seerSeat = s.getAliveSeatOfRole(WerewolfRole.SEER);
        assertNotNull(seerSeat);
        int dead = victim;
        assertThrows(ServiceException.class, () -> WerewolfEngine.act(s, seerSeat, WerewolfAction.seerCheck(dead)));
    }

    @Test
    void guardCannotRepeatTargetTwoNightsRunning()
    {
        WerewolfGameState s = newGame(10);
        int guard = seatOfRole(s, WerewolfRole.GUARD);
        int target = s.getAliveSeats().stream().filter(seat -> !s.player(seat).isWolf()
                && seat != guard).findFirst().orElseThrow();
        WerewolfEngine.act(s, guard, WerewolfAction.guard(target));
        // 强行进入第二夜守卫步（模拟跨过白天流程后直接调 enterNight 语义）
        s.setPhase(WerewolfPhase.GUARD);
        s.setCurrentSeat(guard);
        assertThrows(ServiceException.class, () -> WerewolfEngine.act(s, guard, WerewolfAction.guard(target)));
        // 换人可以
        int other = s.getAliveSeats().stream().filter(seat -> seat != target && seat != guard
                && !s.player(seat).isWolf()).findFirst().orElseThrow();
        assertDoesNotThrow(() -> WerewolfEngine.act(s, guard, WerewolfAction.guard(other)));
    }

    private static void assertDoesNotThrow(Runnable runnable)
    {
        runnable.run();
    }

    @Test
    void witchCanUseOnlyOnePotionPerNight()
    {
        WerewolfGameState s = newGame(9);
        int wolf = wolfSeats(s).get(0);
        int victim = s.getAliveSeats().stream().filter(seat -> !s.player(seat).isWolf()).findFirst().orElseThrow();
        WerewolfEngine.act(s, wolf, WerewolfAction.wolfKill(victim));
        int seer = seatOfRole(s, WerewolfRole.SEER);
        WerewolfEngine.act(s, seer, WerewolfAction.seerSkip());
        int witch = seatOfRole(s, WerewolfRole.WITCH);
        assertEquals(WerewolfPhase.WITCH, s.getPhase());
        // 解药后再毒 → 拒绝（一晚一瓶）
        WerewolfEngine.act(s, witch, WerewolfAction.witchSave());
        assertEquals(WerewolfPhase.SPEECH, s.getPhase());
        // 解药已用,同一晚毒药不可用（已进入白天,毒药动作不在合法清单）
        assertFalse(WerewolfEngine.legalActions(s, witch).contains(WerewolfActionType.WITCH_POISON));
        assertTrue(s.player(victim).isAlive());
    }

    @Test
    void guardAndSaveTogetherKeepVictimAlive()
    {
        WerewolfGameState s = newGame(10);
        int guard = seatOfRole(s, WerewolfRole.GUARD);
        int victim = s.getAliveSeats().stream().filter(seat -> !s.player(seat).isWolf()
                && seat != guard).findFirst().orElseThrow();
        WerewolfEngine.act(s, guard, WerewolfAction.guard(victim));
        int wolf = wolfSeats(s).get(0);
        WerewolfEngine.act(s, wolf, WerewolfAction.wolfKill(victim));
        int seer = seatOfRole(s, WerewolfRole.SEER);
        WerewolfEngine.act(s, seer, WerewolfAction.seerSkip());
        int witch = seatOfRole(s, WerewolfRole.WITCH);
        WerewolfEngine.act(s, witch, WerewolfAction.witchSave());
        // 同守同救:目标存活,平安夜
        assertTrue(s.player(victim).isAlive());
        assertTrue(s.getDawnDeaths().isEmpty());
    }

    @Test
    void poisonedHunterCannotShoot()
    {
        WerewolfGameState s = newGame(10);
        int guard = seatOfRole(s, WerewolfRole.GUARD);
        WerewolfEngine.act(s, guard, WerewolfAction.guard(null));
        int wolf = wolfSeats(s).get(0);
        int hunter = seatOfRole(s, WerewolfRole.HUNTER);
        // 空刀+毒猎人 → 天亮猎人中毒出局且无枪
        WerewolfEngine.act(s, wolf, WerewolfAction.wolfKill(null));
        int seer = seatOfRole(s, WerewolfRole.SEER);
        WerewolfEngine.act(s, seer, WerewolfAction.seerSkip());
        int witch = seatOfRole(s, WerewolfRole.WITCH);
        WerewolfEngine.act(s, witch, WerewolfAction.witchPoison(hunter));
        assertFalse(s.player(hunter).isAlive());
        assertEquals(WerewolfPhase.SPEECH, s.getPhase());
        assertNotEquals(hunter, s.getPendingShotSeat() == null ? -1 : s.getPendingShotSeat());
        // 女巫毒猎人后直接天亮进入白天
        assertTrue(s.getDawnDeaths().contains(hunter));
        assertFalse(WerewolfEngine.legalActions(s, hunter).contains(WerewolfActionType.HUNTER_SHOT));
        assertEquals(WerewolfPhase.SPEECH, s.getPhase());
    }

    private static Integer seatOfRoleAliveOrNull(WerewolfGameState s, WerewolfRole role)
    {
        return s.getAliveSeatOfRole(role);
    }

    // ---------------------------------------------------------------- 白天

    @Test
    void tieVoteExilesNobodyAndNightComes()
    {
        WerewolfGameState s = newGame(9);
        // 直接送进投票:清空夜晚,伪造白天
        s.setPhase(WerewolfPhase.VOTE);
        s.setCurrentSeat(null);
        List<Integer> alive = s.getAliveSeats();
        // 两两互投制造平票（alive 为奇数时加一张弃票）
        for (int i = 0; i < alive.size(); i++)
        {
            int voter = alive.get(i);
            int target = alive.get((i + 1) % alive.size());
            if (i == alive.size() - 1 && alive.size() % 2 == 1)
            {
                WerewolfEngine.act(s, voter, WerewolfAction.voteAbstain());
            }
            else
            {
                WerewolfEngine.act(s, voter, WerewolfAction.vote(target));
            }
        }
        // 平票无人放逐,进入下一夜
        assertEquals(WerewolfPhase.WOLF, s.getPhase());
        assertEquals(2, s.getDayNo());
    }

    @Test
    void doubleVoteIsRejected()
    {
        WerewolfGameState s = newGame(9);
        s.setPhase(WerewolfPhase.VOTE);
        List<Integer> alive = s.getAliveSeats();
        int voter = alive.get(0);
        WerewolfEngine.act(s, voter, WerewolfAction.voteAbstain());
        assertThrows(ServiceException.class, () -> WerewolfEngine.act(s, voter, WerewolfAction.voteAbstain()));
    }

    @Test
    void wolfWinWhenWolvesReachParity()
    {
        WerewolfGameState s = newGame(6);
        // 直接待测判定:令 2 名平民出局 → 2狼 2好,狼胜条件成立
        s.getPlayers().stream().filter(p -> p.getRole() == WerewolfRole.VILLAGER)
                .limit(2).forEach(p -> {
                    p.setAlive(false);
                    p.setDeathDay(1);
                    p.setDeathCause(WerewolfEngine.CAUSE_POISON);
                });
        List<WerewolfAudit> audits = new ArrayList<>();
        assertTrue(WerewolfEngine.checkWin(s, audits));
        assertEquals(WerewolfCamp.WOLF, s.getSettlement().getWinnerCamp());
        assertTrue(s.isFinished());
    }

    // ---------------------------------------------------------------- 超时与机器人

    @Test
    void killedHunterCanShootBeforeDayStarts()
    {
        var s = newGame(9);
        int hunter = seatOfRole(s, WerewolfRole.HUNTER);
        int wolf = wolfSeats(s).get(0);
        WerewolfEngine.act(s, wolf, WerewolfAction.wolfKill(hunter));
        WerewolfEngine.act(s, seatOfRole(s, WerewolfRole.SEER), WerewolfAction.seerSkip());
        WerewolfEngine.act(s, seatOfRole(s, WerewolfRole.WITCH), WerewolfAction.witchSkip());
        assertEquals(WerewolfPhase.SHOT, s.getPhase());
        assertTrue(WerewolfEngine.legalActions(s, hunter).contains(WerewolfActionType.HUNTER_SHOT));
        assertTrue(WerewolfEngine.legalTargets(s, hunter).contains(wolf));
        WerewolfEngine.act(s, hunter, WerewolfAction.hunterShot(wolf));
        assertFalse(s.player(wolf).isAlive());
        assertEquals(WerewolfPhase.SPEECH, s.getPhase());
    }

    @Test
    void botTimerStopsAtNextHumanTurn()
    {
        var s = newGame(9);
        wolfSeats(s).forEach(i -> s.player(i).setBot(true));
        WerewolfEngine.onTimer(s, false);
        assertEquals(WerewolfPhase.SEER, s.getPhase());
        assertTrue(s.getSeerChecks().isEmpty());
        assertTrue(WerewolfEngine.onTimer(s, false).isEmpty());
    }

    @Test
    void botsWaitForHumanWolvesAndDoNotCastHumanVotes()
    {
        var s = newGame(9);
        int bot = wolfSeats(s).get(0);
        s.player(bot).setBot(true);
        assertTrue(WerewolfEngine.onTimer(s, false).isEmpty());
        assertEquals(WerewolfPhase.WOLF, s.getPhase());
        s.setPhase(WerewolfPhase.VOTE);
        var audits = WerewolfEngine.onTimer(s, false);
        assertEquals(1, audits.size());
        assertTrue(audits.get(0).auto());
        assertEquals(List.of(bot), new ArrayList<>(s.getVotes().keySet()));
        assertEquals(WerewolfPhase.VOTE, s.getPhase());
    }

    @Test
    void poisonedHunterCannotShootEvenWhenAlsoAttacked()
    {
        var s = newGame(9);
        int hunter = seatOfRole(s, WerewolfRole.HUNTER);
        WerewolfEngine.act(s, wolfSeats(s).get(0), WerewolfAction.wolfKill(hunter));
        WerewolfEngine.act(s, seatOfRole(s, WerewolfRole.SEER), WerewolfAction.seerSkip());
        WerewolfEngine.act(s, seatOfRole(s, WerewolfRole.WITCH), WerewolfAction.witchPoison(hunter));
        assertFalse(s.player(hunter).isAlive());
        assertEquals(WerewolfPhase.SPEECH, s.getPhase());
        assertTrue(WerewolfEngine.legalActions(s, hunter).isEmpty());
    }

    @Test
    void wolfChatIsVisibleToTeamButNotPersisted() throws Exception
    {
        var s = newGame(9);
        var audits = WerewolfEngine.act(s, wolfSeats(s).get(0), WerewolfAction.wolfChat("仅同伴可见"));
        assertEquals("仅同伴可见", s.getWolfChats().get(0).getText());
        assertTrue(audits.isEmpty());
        var json = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(s);
        assertFalse(json.contains("仅同伴可见"));
    }

    @Test
    void timeoutAdvancesEveryPhaseWithoutStalling()
    {
        WerewolfGameState s = newGame(9);
        int guard = 0;
        // 最多 40 次超时推进,必须到达白天或终局（引擎任何阶段都不允许卡死）
        for (int i = 0; i < 40; i++)
        {
            if (s.isFinished() || s.getPhase() == WerewolfPhase.SPEECH)
            {
                break;
            }
            WerewolfEngine.onTimeout(s);
            guard++;
        }
        assertTrue(s.getPhase() == WerewolfPhase.SPEECH || s.isFinished(),
                () -> "超时推进后卡在 " + s.getPhase());
        assertTrue(guard < 40);
    }

    @Test
    void allBotGameShouldReachSettlement()
    {
        WerewolfRuleConfig rule = WerewolfRuleConfig.preset(6);
        List<WerewolfSeatInit> seats = new ArrayList<>();
        for (long id = 1; id <= 6; id++)
        {
            seats.add(seat(id, true));
        }
        WerewolfGameState s = WerewolfEngine.newGame(1L, seats, rule, new SecureRandom()).state();
        int guard = 0;
        while (!s.isFinished() && guard++ < 400)
        {
            WerewolfEngine.onTimeout(s);
            if (s.isFinished())
            {
                break;
            }
            // 机器人发言也在 onTimeout 内完成;投票平票循环有天数上限保护
            if (s.getDayNo() > 60)
            {
                break;
            }
        }
        assertTrue(s.isFinished(), "全机器人整局应能分出胜负");
        assertNotNull(s.getSettlement().getWinnerCamp());
        assertEquals(6, s.getSettlement().getEntries().size());
        // 终局全员亮牌由 ViewBuilder 负责;结算条目必须带角色
        for (WerewolfSettlement.Entry entry : s.getSettlement().getEntries())
        {
            assertNotNull(entry.getRole());
        }
    }

    @Test
    void serializationRoundTripKeepsState()
    {
        WerewolfGameState s = newGame(9);
        int wolf = wolfSeats(s).get(0);
        WerewolfEngine.act(s, wolf, WerewolfAction.wolfKill(null));
        com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        String json;
        try
        {
            json = mapper.writeValueAsString(s);
        }
        catch (Exception exception)
        {
            throw new IllegalStateException(exception);
        }
        WerewolfGameState restored;
        try
        {
            restored = mapper.readValue(json, WerewolfGameState.class);
        }
        catch (Exception exception)
        {
            throw new IllegalStateException(exception);
        }
        assertEquals(s.getPhase(), restored.getPhase());
        assertEquals(s.getDayNo(), restored.getDayNo());
        assertEquals(s.getPlayers().size(), restored.getPlayers().size());
        // 反序列化后可继续行动（瞬态随机源懒重建,getRandom 恒非 null 是设计使然）
        assertDoesNotThrow(() -> WerewolfEngine.onTimeout(restored));
    }
}
