package com.lxq.cloud.module.game.werewolf.engine;

import com.lxq.cloud.module.game.vo.WerewolfStateVO;
import com.lxq.cloud.module.game.werewolf.enums.WerewolfPhase;
import com.lxq.cloud.module.game.werewolf.enums.WerewolfRole;

import java.security.SecureRandom;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 脱敏红线单测：他人身份不可见/狼同伴互见/夜晚行动者隐藏/投票计数不泄内容/终局亮牌。
 *
 * @author lxq
 */
class WerewolfViewBuilderTest
{
    private static List<WerewolfSeatInit> humanSeats(int count)
    {
        List<WerewolfSeatInit> seats = new ArrayList<>();
        for (long id = 1; id <= count; id++)
        {
            seats.add(new WerewolfSeatInit(id, false, "玩家" + id));
        }
        return seats;
    }

    @Test
    void otherRolesAreHiddenUntilFinish()
    {
        WerewolfGameState s = WerewolfEngine.newGame(1L, humanSeats(9),
                WerewolfRuleConfig.preset(9), new SecureRandom()).state();
        // 选一个平民视角（随机分牌下必存在:9人板有 3 平民）
        int viewer = s.getPlayers().stream()
                .filter(p -> p.getRole() == WerewolfRole.VILLAGER)
                .findFirst().orElseThrow().getSeatNo();
        WerewolfStateVO vo = WerewolfViewBuilder.forState(1L, "W01", "PLAYING", s,
                basesFor(s), viewer, 1L);
        for (WerewolfSeatView view : seatViews(vo))
        {
            if (view.seatNo == viewer)
            {
                assertEquals("VILLAGER", view.role);
            }
            else
            {
                assertNull(view.role, () -> "平民视角不应看到 " + view.seatNo + " 号身份");
            }
        }
        // 狼人视角可见同伴
        int wolfSeat = s.getAliveWolfSeats().get(0);
        WerewolfStateVO wolfVo = WerewolfViewBuilder.forState(1L, "W01", "PLAYING", s,
                basesFor(s), wolfSeat, 1L);
        for (WerewolfSeatView view : seatViews(wolfVo))
        {
            if (s.player(view.seatNo).isWolf())
            {
                assertEquals("WEREWOLF", view.role);
            }
            else
            {
                assertNull(view.role);
            }
        }
        // 终局全员亮牌
        s.getPlayers().forEach(p -> p.setAlive(p.getRole() == WerewolfRole.WEREWOLF));
        WerewolfEngine.checkWin(s, new ArrayList<>());
        WerewolfStateVO overVo = WerewolfViewBuilder.forState(1L, "W01", "SETTLED", s,
                basesFor(s), 0, 1L);
        for (WerewolfSeatView view : seatViews(overVo))
        {
            assertNotEquals(null, view.role);
        }
        assertTrue(overVo.getSeats().stream().allMatch(seat -> seat.getRole() != null));
    }

    @Test
    void broadcastBuildsIndependentViewsFromSharedSeats()
    {
        var state = WerewolfEngine.newGame(1L, humanSeats(9),
                WerewolfRuleConfig.preset(9), new SecureRandom()).state();
        var bases = basesFor(state);
        var views = state.getPlayers().stream()
                .map(p -> WerewolfViewBuilder.forState(1L, "W01", "PLAYING", state, bases, p.getSeatNo(), 1L))
                .toList();
        // 实际推送在构造完所有人的快照之后才序列化。
        for (var view : views)
        {
            for (var seat : view.getSeats())
            {
                var player = state.player(seat.getSeatNo());
                boolean visible = view.getMySeat().equals(seat.getSeatNo())
                        || (state.player(view.getMySeat()).isWolf() && player.isWolf());
                assertEquals(visible ? player.getRole().name() : null, seat.getRole());
                assertEquals(visible ? player.getRole().getDisplayName() : null, seat.getRoleLabel());
            }
        }
        assertTrue(bases.stream().allMatch(seat -> seat.getRole() == null));
    }

    private record WerewolfSeatView(int seatNo, String role)
    {
    }

    private static List<WerewolfSeatView> seatViews(WerewolfStateVO vo)
    {
        return vo.getSeats().stream()
                .map(seat -> new WerewolfSeatView(seat.getSeatNo(), seat.getRole()))
                .toList();
    }

    private static List<com.lxq.cloud.module.game.vo.WerewolfSeatVO> basesFor(WerewolfGameState s)
    {
        List<com.lxq.cloud.module.game.vo.WerewolfSeatVO> bases = new ArrayList<>();
        for (WerewolfPlayerState player : s.getPlayers())
        {
            com.lxq.cloud.module.game.vo.WerewolfSeatVO seat = new com.lxq.cloud.module.game.vo.WerewolfSeatVO();
            seat.setRoomId(s.getRoomId());
            seat.setSeatNo(player.getSeatNo());
            seat.setUserId(player.getUserId());
            seat.setNickName(player.getNickName());
            seat.setIsBot(player.isBot());
            seat.setReady(1);
            bases.add(seat);
        }
        return bases;
    }

    @Test
    void nightStepSeatOnlyVisibleToActor()
    {
        // 有守卫板子(10人)开局进守卫步
        WerewolfGameState s = WerewolfEngine.newGame(1L, humanSeats(10),
                WerewolfRuleConfig.preset(10), new SecureRandom()).state();
        assertEquals(WerewolfPhase.GUARD, s.getPhase());
        int guard = s.getAliveSeatOfRole(WerewolfRole.GUARD);
        WerewolfStateVO actorVo = WerewolfViewBuilder.forState(1L, "W01", "PLAYING", s,
                basesFor(s), guard, 1L);
        assertEquals(guard, actorVo.getCurrentSeat());
        assertEquals("夜晚·守卫行动", actorVo.getPhaseName());
        int other = (guard + 1) % s.playerCount();
        WerewolfStateVO otherVo = WerewolfViewBuilder.forState(1L, "W01", "PLAYING", s,
                basesFor(s), other, 1L);
        assertNull(otherVo.getCurrentSeat());
        assertEquals("夜晚·天黑请闭眼", otherVo.getPhaseName());
        // 观战者:无身份无行动面板
        WerewolfStateVO watchVo = WerewolfViewBuilder.forState(1L, "W01", "PLAYING", s,
                basesFor(s), -1, 1L);
        assertNull(watchVo.getCurrentSeat());
        assertNull(watchVo.getMyRole());
        assertNull(watchVo.getMyOptions());
    }

    @Test
    void seerCheckResultOnlyForSeer()
    {
        WerewolfGameState s = WerewolfEngine.newGame(1L, humanSeats(9),
                WerewolfRuleConfig.preset(9), new SecureRandom()).state();
        int wolf = s.getAliveWolfSeats().get(0);
        WerewolfEngine.act(s, wolf, WerewolfAction.wolfKill(null));
        int seer = s.getAliveSeatOfRole(WerewolfRole.SEER);
        int target = s.getAliveSeats().stream().filter(seat -> !s.player(seat).isWolf()
                && seat != seer).findFirst().orElseThrow();
        WerewolfEngine.act(s, seer, WerewolfAction.seerCheck(target));
        int witch = s.getAliveSeatOfRole(WerewolfRole.WITCH);
        WerewolfEngine.act(s, witch, WerewolfAction.witchSkip());
        // 预言家视角:myOptions.seerChecks 有结果
        com.lxq.cloud.module.game.vo.WerewolfStateVO seerVo = WerewolfViewBuilder.forState(
                1L, "W01", "PLAYING", s, basesFor(s), seer, 1L);
        assertTrue(seerVo.getMyOptions().getSeerChecks().containsKey(target));
        // 他人视角:无
        com.lxq.cloud.module.game.vo.WerewolfStateVO otherVo = WerewolfViewBuilder.forState(
                1L, "W01", "PLAYING", s, basesFor(s), (seer + 1) % s.playerCount(), 1L);
        assertTrue(otherVo.getMyOptions().getSeerChecks().isEmpty());
    }

    @Test
    void witchKnowsVictimOnlyInWitchPhase()
    {
        WerewolfGameState s = WerewolfEngine.newGame(1L, humanSeats(9),
                WerewolfRuleConfig.preset(9), new SecureRandom()).state();
        int wolf = s.getAliveWolfSeats().get(0);
        int victim = s.getAliveSeats().stream().filter(seat -> !s.player(seat).isWolf()).findFirst().orElseThrow();
        WerewolfEngine.act(s, wolf, WerewolfAction.wolfKill(victim));
        int seer = s.getAliveSeatOfRole(WerewolfRole.SEER);
        WerewolfEngine.act(s, seer, WerewolfAction.seerSkip());
        int witch = s.getAliveSeatOfRole(WerewolfRole.WITCH);
        assertEquals(WerewolfPhase.WITCH, s.getPhase());
        com.lxq.cloud.module.game.vo.WerewolfStateVO witchVo = WerewolfViewBuilder.forState(
                1L, "W01", "PLAYING", s, basesFor(s), witch, 1L);
        assertEquals(victim, witchVo.getMyOptions().getWitchKnownVictim());
        // 他人不可见
        com.lxq.cloud.module.game.vo.WerewolfStateVO otherVo = WerewolfViewBuilder.forState(
                1L, "W01", "PLAYING", s, basesFor(s), (witch + 1) % s.playerCount(), 1L);
        assertNull(otherVo.getMyOptions().getWitchKnownVictim());
    }
}
