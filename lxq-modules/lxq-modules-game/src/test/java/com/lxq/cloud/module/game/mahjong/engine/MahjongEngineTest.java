package com.lxq.cloud.module.game.mahjong.engine;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.game.mahjong.enums.MahjongActionType;
import com.lxq.cloud.module.game.mahjong.enums.MahjongFan;
import com.lxq.cloud.module.game.mahjong.enums.MahjongMeldKind;
import com.lxq.cloud.module.game.mahjong.enums.MahjongPhase;
import com.lxq.cloud.module.game.vo.MahjongOptionsVO;
import com.lxq.common.core.exception.ServiceException;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Random;

import static com.lxq.cloud.module.game.mahjong.engine.MahjongTestSupport.W;
import static com.lxq.cloud.module.game.mahjong.engine.MahjongTestSupport.fixed;
import static com.lxq.cloud.module.game.mahjong.engine.MahjongTestSupport.lonelyHands;
import static com.lxq.cloud.module.game.mahjong.engine.MahjongTestSupport.seats;
import static com.lxq.cloud.module.game.mahjong.engine.MahjongTestSupport.tiles;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 麻将引擎流程测试：开局发牌、出牌限制（红中）、碰杠窗口与优先级、杠后尾部补牌、自摸胡、
 * 流局、结算数学、超时默认、字牌碰杠、无吃、快照序列化往返（重连）。
 *
 * @author lxq
 */
class MahjongEngineTest
{
    private final MahjongEngine engine = new MahjongEngine(30);

    private static final String H0_FULL = "1m2m3m 4p5p6p 7s8s9s 1p1p1p 5s5s";

    // ==================== 开局 ====================

    @Test
    void newGameShouldDealAndDealerDraws()
    {
        for (boolean honors : new boolean[] {false, true})
        {
            MahjongRuleConfig rule = MahjongRuleConfig.defaults();
            rule.setIncludeHonors(honors);
            MahjongEngine.MahjongStart start = engine.newGame(1L, seats(), rule, new Random(7L));
            MahjongGameState s = start.state();
            assertEquals(4, s.getPlayers().size());
            assertEquals(14, s.player(0).getHand().size(), "庄家已摸牌");
            for (int seat = 1; seat < 4; seat++)
            {
                assertEquals(13, s.player(seat).getHand().size());
            }
            assertEquals(rule.poolSize() - 53, s.getWall().size());
            assertEquals(MahjongPhase.DRAWN, s.getPhase());
            assertEquals(0, s.getTurnSeat());
            assertTrue(s.player(0).getHand().contains(s.getDrawnTile()));
            assertTrue(System.currentTimeMillis() < s.getDeadline(), "截止时间在未来");
            MahjongOptionsVO o = MahjongEngine.options(s, 0);
            assertTrue(o.getMyTurn() && o.getMustDiscard());
            assertFalse(MahjongEngine.options(s, 1).getMyTurn());
            assertEquals(2, start.audits().size(), "START + 首摸 DRAW");
            assertEquals(MahjongEngine.AUDIT_START, start.audits().get(0).action());
            assertEquals("AI·东风", MahjongEngine.displayName(null, 0, true));
            // 守恒：手牌 + 牌墙 = 牌池
            List<String> all = new java.util.ArrayList<>(s.getWall());
            s.getPlayers().forEach(p -> all.addAll(p.getHand()));
            assertEquals(rule.poolSize(), all.size());
            assertEquals(4, MahjongTiles.count(all, W), "红中恒 4 张");
        }
    }

    @Test
    void newGameShouldRequireFourSeats()
    {
        List<MahjongEngine.MahjongSeatInit> three = seats().subList(0, 3);
        ServiceException ex = assertThrows(ServiceException.class, () -> engine.newGame(1L, three, null, new Random(1L)));
        assertTrue(ex.getMessage().contains("4"));
    }

    // ==================== 出牌限制 ====================

    @Test
    void redCenterAlwaysRejectedEvenWithForgedRule()
    {
        String[] hands = lonelyHands("1m2m3m 4p5p6p 7s8s9s 1p1p1p " + W + W, "9p9p 1p2p 4s5s 7m8m 3p6p 8s 2s5s");
        hands[2] = "2p4p8p 3s6s9s 4m7m 9m 5p 7p 1s 7s";
        hands[3] = "1p6p 4s8s 2m5m 8m 3p 6m 1s7s 9s 3m";
        MahjongGameState s = fixed(null, hands, "9m 9p", 0, W);
        ServiceException ex = assertThrows(ServiceException.class,
                () -> engine.act(s, 0, MahjongAction.discard(W)));
        assertTrue(ex.getMessage().contains("红中"));

        MahjongRuleConfig open = MahjongRuleConfig.defaults();
        open.setZhongCanDiscard(true);
        MahjongGameState s2 = fixed(open, hands, "9m 9p", 0, W);
        for (MahjongAction action : List.of(MahjongAction.discard(W), MahjongAction.peng(W),
                MahjongAction.gang(W, MahjongMeldKind.MING_GANG), MahjongAction.gang(W, MahjongMeldKind.AN_GANG),
                MahjongAction.gang(W, MahjongMeldKind.BU_GANG)))
        {
            assertTrue(assertThrows(ServiceException.class, () -> engine.act(s2, 0, action)).getMessage().contains("红中"));
        }
        assertFalse(MahjongEngine.options(s2, 0).getLegalDiscards().contains(W));
    }

    @Test
    void discardShouldRejectTileNotInHandAndOutOfTurn()
    {
        String[] hands = lonelyHands(H0_FULL, "9p9p 1p2p 4s5s 7m8m 3p6p 8s 2s5s");
        hands[2] = "2p4p8p 3s6s9s 4m7m 9m 5p 7p 1s 7s";
        hands[3] = "1p6p 4s8s 2m5m 8m 3p 6m 1s7s 9s 3m";
        MahjongGameState s = fixed(null, hands, "9m 9p", 0, "5s");
        assertTrue(assertThrows(ServiceException.class, () -> engine.act(s, 0, MahjongAction.discard("9m"))).getMessage().contains("没有"));
        assertTrue(assertThrows(ServiceException.class, () -> engine.act(s, 1, MahjongAction.discard("9p"))).getMessage().contains("轮到"));
        assertTrue(assertThrows(ServiceException.class, () -> engine.act(s, 0, MahjongAction.discard(null))).getMessage().contains("选择"));
        assertTrue(assertThrows(ServiceException.class, () -> engine.act(s, 0, MahjongAction.discard("xx"))).getMessage().contains("没有"));
    }

    @Test
    void chiOnlyWhenEnabledForNextSeat()
    {
        String[] hands = {"3m", "1m2m4m5m", "1m2m", "8m9m"};
        MahjongGameState closed = fixed(null, hands, "5s", 0, "3m");
        engine.act(closed, 0, MahjongAction.discard("3m"));
        assertNull(closed.getClaim());
        MahjongRuleConfig rule = MahjongRuleConfig.defaults();
        rule.setEnableChi(true);
        MahjongGameState s = fixed(rule, hands, "5s", 0, "3m");
        engine.act(s, 0, MahjongAction.discard("3m"));
        assertEquals(List.of(1), MahjongEngine.pendingSeats(s));
        assertEquals(tiles("1m2m3m"), MahjongEngine.options(s, 1).getChiStarts());
        MahjongActionType chi = MahjongActionType.CHI;
        assertThrows(ServiceException.class, () -> engine.act(s, 2, new MahjongAction(chi, "1m", null)));
        assertThrows(ServiceException.class, () -> engine.act(s, 1, new MahjongAction(chi, "4m", null)));
        engine.act(s, 1, new MahjongAction(chi, "2m", null));
        assertEquals(tiles("1m5m"), s.player(1).getHand());
        assertEquals("2m", s.player(1).getMelds().get(0).getTile());
        assertNull(s.getDrawnTile());
        assertEquals(1, s.getTurnSeat());
        assertEquals(1, s.getWall().size());
    }

    @Test
    void discardWinRequiresRoomPermissionAndOnlyDiscarderPays() throws Exception
    {
        String[] hands = {"3m zhong", "1m2m 4p5p6p 7s8s9s 1p1p1p 5s5s", "3m3m5p", "8s"};
        MahjongGameState closed = fixed(null, hands, "1s", 0, "3m");
        engine.act(closed, 0, MahjongAction.discard("3m"));
        assertThrows(ServiceException.class, () -> engine.act(closed, 1, MahjongAction.hu()));
        assertNull(closed.getSettlement());

        MahjongRuleConfig rule = MahjongRuleConfig.defaults();
        rule.setBaseScore(3);
        rule.setOnlySelfDraw(false);
        rule.setEnableChi(true);
        MahjongGameState s = fixed(rule, hands, "1s", 0, "3m");
        engine.act(s, 0, MahjongAction.discard("3m"));
        assertTrue(MahjongEngine.options(s, 1).getCanHu());
        engine.act(s, 2, MahjongAction.peng("3m"));
        ObjectMapper mapper = new ObjectMapper();
        MahjongGameState restored = mapper.readValue(mapper.writeValueAsString(s), MahjongGameState.class);
        engine.act(restored, 1, MahjongAction.hu());
        assertEquals(List.of(-3, 3, 0, 0), restored.getSettlement().getDeltas());
        assertTrue(restored.getSettlement().getEndReason().contains("点炮"));
        assertTrue(restored.player(0).getDiscards().get(0).isClaimed());
        assertEquals(14, restored.player(1).getHand().size());
        assertTrue(restored.player(2).getMelds().isEmpty());
    }

    @Test
    void redCenterRestrictionAppliesToWinnerEvenWhenChiIsAvailable()
    {
        for (boolean allow : List.of(false, true))
        {
            MahjongRuleConfig rule = MahjongRuleConfig.defaults();
            rule.setEnableChi(true);
            rule.setOnlySelfDraw(false);
            rule.setAllowDiscardHuWithZhong(allow);
            String[] hands = {"3m", "1m2m 4p5p6p 7s8s9s 1p1p1p 5s zhong", "6m", "8m"};
            MahjongGameState s = fixed(rule, hands, "5s", 0, "3m");
            engine.act(s, 0, MahjongAction.discard("3m"));
            assertEquals(allow, MahjongEngine.options(s, 1).getCanHu());
            if (allow)
            {
                engine.act(s, 1, MahjongAction.hu());
                assertEquals(0, s.getSettlement().getDiscarderSeat());
                assertEquals(List.of(-1, 1, 0, 0), s.getSettlement().getDeltas());
            }
            else
            {
                assertThrows(ServiceException.class, () -> engine.act(s, 1, MahjongAction.hu()));
                assertNull(s.getSettlement());
                engine.act(s, 1, MahjongAction.pass());
                assertTrue(MahjongEngine.options(s, 1).getCanHu(), "有红中仍可自摸");
            }
        }
    }

    @Test
    void samePriorityWinsByDistanceAndPengBeatsChi()
    {
        MahjongRuleConfig rule = MahjongRuleConfig.defaults();
        rule.setEnableChi(true);
        rule.setOnlySelfDraw(false);
        String waiting = "1m2m 4p5p6p 7s8s9s 1p2p3p 5s5s";
        MahjongGameState s = fixed(rule, new String[]{"3m", waiting, waiting, "8m"}, "5p", 0, "3m");
        engine.act(s, 0, MahjongAction.discard("3m"));
        engine.act(s, 2, MahjongAction.hu());
        assertNull(s.getSettlement());
        engine.act(s, 1, MahjongAction.hu());
        assertEquals(1, s.getSettlement().getWinnerSeat());

        s = fixed(rule, new String[]{"3m", "1m2m4m", "3m3m5p", "8m"}, "5p", 0, "3m");
        engine.act(s, 0, MahjongAction.discard("3m"));
        engine.act(s, 1, new MahjongAction(MahjongActionType.CHI, "1m", null));
        engine.act(s, 2, MahjongAction.peng("3m"));
        assertEquals(2, s.getTurnSeat());
        assertEquals(tiles("1m2m4m"), s.player(1).getHand());
    }

    @Test
    void exposedSequenceCannotScoreAllTripletsOrUseHonors()
    {
        MahjongRuleConfig rule = MahjongRuleConfig.defaults();
        rule.setEnableChi(true);
        rule.setIncludeHonors(true);
        MahjongGameState s = fixed(rule, new String[]{"east", "south west zhong", "5p", "8m"}, "5p", 0, "east");
        engine.act(s, 0, MahjongAction.discard("east"));
        assertNull(s.getClaim());
        assertEquals(MahjongFan.PING_HU, MahjongHandParser.shape(tiles("1p1p1p 2s2s2s 3m3m3m 6s6s"),
                List.of(MahjongMeld.of(MahjongMeldKind.CHI, "1m", 0)), W, rule));
    }

    @Test
    void bogusRedCenterClaimCannotConsumeARealDiscard()
    {
        MahjongGameState s = fixed(null, new String[]{"3m", "3m3m3m zhong", "5p", "8m"}, "5p", 0, "3m");
        engine.act(s, 0, MahjongAction.discard("3m"));
        for (MahjongAction action : List.of(MahjongAction.peng(W), MahjongAction.gang(W, MahjongMeldKind.MING_GANG)))
        {
            assertTrue(assertThrows(ServiceException.class, () -> engine.act(s, 1, action)).getMessage().contains("红中"));
            assertTrue(s.getClaim().getResponses().isEmpty());
        }
        engine.act(s, 1, MahjongAction.peng("3m"));
        assertEquals("3m", s.player(1).getMelds().get(0).getTile());
    }

    @Test
    void cannotClaimIntoAnAllWildHandButLastDrawCanWin()
    {
        MahjongRuleConfig rule = MahjongRuleConfig.defaults();
        rule.setEnableChi(true);
        for (String hand : List.of("1m2m zhong zhong", "3m3m zhong zhong"))
        {
            MahjongGameState s = fixed(rule, new String[]{"3m", hand, "8p", "9s"}, "5s", 0, "3m");
            for (String tile : tiles("1p2p3p"))
            {
                s.player(1).getMelds().add(MahjongMeld.of(MahjongMeldKind.PENG, tile, 0));
            }
            engine.act(s, 0, MahjongAction.discard("3m"));
            assertNull(s.getClaim(), "吃碰后只有两张红中，不能合法出牌");
            assertEquals("5s", s.getDrawnTile());
        }
        MahjongGameState drawn = fixed(rule, new String[]{"zhong zhong", "4m", "8p", "9s"}, "5s", 0, W);
        for (String tile : tiles("1p2p3p4p"))
        {
            drawn.player(0).getMelds().add(MahjongMeld.of(MahjongMeldKind.PENG, tile, 1));
        }
        assertTrue(MahjongEngine.options(drawn, 0).getCanHu());
        engine.onTimeout(drawn);
        assertEquals(0, drawn.getSettlement().getWinnerSeat());
    }

    // ==================== 出牌 → 下家摸牌 ====================

    @Test
    void discardWithoutClaimsShouldLetNextSeatDrawFromWallFront()
    {
        String[] hands = lonelyHands(H0_FULL, "9p9p 1p2p 4s5s 7m8m 3p6p 8s 2s5s");
        hands[2] = "2p4p8p 3s6s9s 4m7m 9m 5p 7p 1s 7s";
        hands[3] = "1p6p 4s8s 2m5m 8m 3p 6m 1s7s 9s 3m";
        MahjongGameState s = fixed(null, hands, "9m 9p", 0, "5s");
        List<MahjongAudit> audits = engine.act(s, 0, MahjongAction.discard("1m"));
        assertEquals(MahjongPhase.DRAWN, s.getPhase());
        assertEquals(1, s.getTurnSeat());
        assertEquals("9m", s.getDrawnTile());
        assertEquals(List.of("9p"), s.getWall());
        assertTrue(s.player(1).getHand().contains("9m"));
        assertEquals(2, audits.size(), "DISCARD + DRAW");
        assertEquals(MahjongEngine.AUDIT_DISCARD, audits.get(0).action());
        assertEquals(MahjongEngine.AUDIT_DRAW, audits.get(1).action());
        assertTrue(audits.get(1).detailJson().contains("\"tile\":\"9m\""), "审计行含摸牌内容（后台可见）");
        String publicLog = s.getLogs().stream().map(MahjongLog::getText).reduce("", (a, b) -> a + b);
        assertTrue(publicLog.contains("打出 一万"));
        assertFalse(publicLog.contains("九万"), "公开日志不得泄露摸到的牌");
    }

    // ==================== 碰杠窗口 ====================

    @Test
    void claimWindowShouldOpenForSeatsHoldingTwoCopies()
    {
        String[] hands = lonelyHands("5m 1m2m3m 4p5p6p 7s8s9s 1p1p1p 5s5s", "5m5m 1p2p 4s5s 7m8m 3p6p 8s 2s9s");
        MahjongGameState s = fixed(null, hands, "9m 9p", 0, "5m");
        engine.act(s, 0, MahjongAction.discard("5m"));
        assertEquals(MahjongPhase.CLAIM, s.getPhase());
        assertNotNull(s.getClaim());
        assertEquals(List.of(1), s.getClaim().getPending());
        assertEquals(0, s.getClaim().getDiscardSeat());
        assertEquals(1, MahjongEngine.pendingSeat(s));
        assertEquals(List.of(1), MahjongEngine.pendingSeats(s));
        MahjongOptionsVO o = MahjongEngine.options(s, 1);
        assertTrue(o.getMyTurn() && o.getCanPeng() && o.getCanPass());
        assertFalse(o.getCanMingGang());
        assertFalse(MahjongEngine.options(s, 2).getMyTurn(), "无关座位不轮到");
        assertTrue(assertThrows(ServiceException.class, () -> engine.act(s, 2, MahjongAction.pass())).getMessage().contains("不能"));
        assertTrue(assertThrows(ServiceException.class, () -> engine.act(s, 1, MahjongAction.discard("1p"))).getMessage().contains("出牌时机"));
    }

    @Test
    void pengShouldTakeTileAndSetMustDiscardWithoutDraw()
    {
        String[] hands = lonelyHands("5m 1m2m3m 4p5p6p 7s8s9s 1p1p1p 5s5s", "5m5m 1p2p 4s5s 7m8m 3p6p 8s 2s9s");
        MahjongGameState s = fixed(null, hands, "9m 9p", 0, "5m");
        engine.act(s, 0, MahjongAction.discard("5m"));
        List<MahjongAudit> audits = engine.act(s, 1, MahjongAction.peng("5m"));
        assertEquals(1, audits.size());
        assertEquals(MahjongEngine.AUDIT_PENG, audits.get(0).action());
        assertEquals(MahjongPhase.DRAWN, s.getPhase());
        assertEquals(1, s.getTurnSeat());
        assertNull(s.getDrawnTile(), "碰后无摸牌");
        assertNull(s.getClaim());
        assertEquals(0, MahjongTiles.count(s.player(1).getHand(), "5m"));
        assertEquals(1, s.player(1).getMelds().size());
        assertEquals(MahjongMeldKind.PENG, s.player(1).getMelds().get(0).getKind());
        assertEquals(0, s.player(1).getMelds().get(0).getFromSeat());
        assertTrue(s.getLastDiscard().isClaimed());
        assertEquals(11, s.player(1).getHand().size());
        assertTrue(assertThrows(ServiceException.class, () -> engine.act(s, 1, MahjongAction.hu())).getMessage().contains("没有摸牌"));
        assertFalse(MahjongEngine.options(s, 1).getCanHu());
        assertEquals(List.of("9m", "9p"), s.getWall(), "碰不摸牌");
    }

    @Test
    void allPassShouldAdvanceToNextDraw()
    {
        String[] hands = lonelyHands("5m 1m2m3m 4p5p6p 7s8s9s 1p1p1p 5s5s", "5m5m 1p2p 4s5s 7m8m 3p6p 8s 2s9s");
        MahjongGameState s = fixed(null, hands, "9m 9p", 0, "5m");
        engine.act(s, 0, MahjongAction.discard("5m"));
        List<MahjongAudit> audits = engine.act(s, 1, MahjongAction.pass());
        assertEquals(List.of(MahjongEngine.AUDIT_PASS, MahjongEngine.AUDIT_DRAW), audits.stream().map(MahjongAudit::action).toList());
        assertEquals(MahjongPhase.DRAWN, s.getPhase());
        assertEquals(1, s.getTurnSeat());
        assertEquals("9m", s.getDrawnTile());
        assertEquals(0, s.player(1).getMelds().size());
    }

    @Test
    void pengPriorityShouldFollowSeatOrderFromDiscarder()
    {
        String[] hands = lonelyHands("5m 1m2m3m 4p5p6p 7s8s9s 1p1p1p 5s5s", "5m5m 1p2p 4s5s 7m8m 3p6p 8s 2s9s");
        hands[2] = "5m5m 2p4p8p 3s6s9s 4m7m 9m 5p 7p 1s";
        MahjongGameState s = fixed(null, hands, "9m 9p", 0, "5m");
        engine.act(s, 0, MahjongAction.discard("5m"));
        assertEquals(List.of(1, 2), s.getClaim().getPending());
        engine.act(s, 2, MahjongAction.peng("5m"));
        assertEquals(MahjongPhase.CLAIM, s.getPhase(), "仍需等待座位 1 表态");
        engine.act(s, 1, MahjongAction.peng("5m"));
        assertEquals(1, s.getTurnSeat(), "同级按离出牌者座位序：座位 1 优先");
        assertEquals(0, s.player(1).getMelds().get(0).getFromSeat());
        assertEquals(0, s.player(2).getMelds().size());
    }

    @Test
    void gangShouldBeatPeng()
    {
        String[] hands = lonelyHands("5m 1m2m3m 4p5p6p 7s8s9s 1p1p1p 5s5s", "5m5m 1p2p 4s5s 7m8m 3p6p 8s 2s9s");
        hands[3] = "5m5m5m 1p6p 4s8s 2m5m 8m 3p 6m 1s7s";
        MahjongGameState s = fixed(null, hands, "9m 9p 5s", 0, "5m");
        engine.act(s, 0, MahjongAction.discard("5m"));
        assertEquals(List.of(1, 3), s.getClaim().getPending());
        engine.act(s, 1, MahjongAction.peng("5m"));
        engine.act(s, 3, MahjongAction.gang("5m", MahjongMeldKind.MING_GANG));
        assertEquals(3, s.getTurnSeat(), "杠优先于碰");
        assertEquals(MahjongMeldKind.MING_GANG, s.player(3).getMelds().get(0).getKind());
        assertEquals(0, s.player(3).getMelds().get(0).getFromSeat());
        assertEquals(0, s.player(1).getMelds().size());
        assertTrue(s.isAfterKong(), "明杠后补牌标记 afterKong");
        assertEquals("5s", s.getDrawnTile(), "杠后从牌墙尾部补牌");
        assertEquals(List.of("9m", "9p"), s.getWall());
        assertEquals(MahjongPhase.DRAWN, s.getPhase());
    }

    @Test
    void duplicateResponseShouldBeRejected()
    {
        String[] hands = lonelyHands("5m 1m2m3m 4p5p6p 7s8s9s 1p1p1p 5s5s", "5m5m 1p2p 4s5s 7m8m 3p6p 8s 2s9s");
        hands[2] = "5m5m 2p4p8p 3s6s9s 4m7m 9m 5p 7p 1s";
        MahjongGameState s = fixed(null, hands, "9m 9p", 0, "5m");
        engine.act(s, 0, MahjongAction.discard("5m"));
        engine.act(s, 1, MahjongAction.pass());
        assertTrue(assertThrows(ServiceException.class, () -> engine.act(s, 1, MahjongAction.pass())).getMessage().contains("已表态"));
        assertTrue(assertThrows(ServiceException.class, () -> engine.act(s, 2, MahjongAction.gang("5m", MahjongMeldKind.MING_GANG))).getMessage().contains("不能杠"));
    }

    // ==================== 杠后补牌 / 杠上开花 ====================

    @Test
    void mingGangThenHuShouldBeGangShangKai()
    {
        String[] hands = lonelyHands("5m 1m2m3m 4p5p6p 7s8s9s 1p1p1p 5s5s",
                "5m5m5m 1m2m3m 4p5p6p 7s8s9s 5s");
        hands[2] = "2p4p8p 3s6s9s 4m7m 9m 5p 7p 1s 7s";
        hands[3] = "1p6p 4s8s 2m5m 8m 3p 6m 1s7s 9s 3m";
        MahjongGameState s = fixed(null, hands, "9m 9p 5s", 0, "5m");
        engine.act(s, 0, MahjongAction.discard("5m"));
        engine.act(s, 1, MahjongAction.gang("5m", MahjongMeldKind.MING_GANG));
        assertEquals("5s", s.getDrawnTile());
        List<MahjongAudit> audits = engine.act(s, 1, MahjongAction.hu());
        assertTrue(s.isFinished());
        assertEquals(MahjongEngine.AUDIT_HU, audits.get(0).action());
        assertEquals(MahjongEngine.AUDIT_SETTLE, audits.get(1).action());
        assertEquals(1, s.getSettlement().getWinnerSeat());
        assertEquals(List.of(MahjongFan.PING_HU, MahjongFan.GANG_SHANG_KAI), s.getSettlement().getFans().stream()
                .map(MahjongFanItem::getCode).map(MahjongFan::valueOf).toList());
        assertEquals(List.of(-3, 9, -3, -3), s.getSettlement().getDeltas(), "平胡 1 + 杠上开花 2 = 3 番，底分 1：每家 3 分");
        assertTrue(s.getSettlement().getEndReason().contains("杠上开花"));
    }

    @Test
    void anGangShouldDrawReplacementFromTail()
    {
        String[] hands = lonelyHands("5m5m5m5m 1m2m3m 4p5p6p 7s8s9s 5s", "9p9p 1p2p 4s5s 7m8m 3p6p 8s 2s5s");
        hands[2] = "2p4p8p 3s6s9s 4m7m 9m 5p 7p 1s 7s";
        hands[3] = "1p6p 4s8s 2m5m 8m 3p 6m 1s7s 9s 3m";
        MahjongGameState s = fixed(null, hands, "9m 9p 5s", 0, "5s");
        List<MahjongAudit> audits = engine.act(s, 0, MahjongAction.gang("5m", MahjongMeldKind.AN_GANG));
        assertEquals(List.of(MahjongEngine.AUDIT_GANG, MahjongEngine.AUDIT_DRAW), audits.stream().map(MahjongAudit::action).toList());
        assertEquals(MahjongMeldKind.AN_GANG, s.player(0).getMelds().get(0).getKind());
        assertNull(s.player(0).getMelds().get(0).getFromSeat());
        assertEquals(0, MahjongTiles.count(s.player(0).getHand(), "5m"));
        assertEquals("5s", s.getDrawnTile());
        assertTrue(s.isAfterKong());
        assertEquals(11, s.player(0).getHand().size(), "14-3=11 张暗手");
        assertTrue(MahjongEngine.options(s, 0).getCanHu());
        engine.act(s, 0, MahjongAction.hu());
        assertEquals(0, s.getSettlement().getWinnerSeat());
        assertEquals(3, s.getSettlement().getTotalFan());
    }

    @Test
    void buGangShouldUpgradePengMeld()
    {
        String[] hands = lonelyHands("5m 1m2m3m 4p5p6p 7s8s9s 5s", "9p9p 1p2p 4s5s 7m8m 3p6p 8s 2s5s");
        hands[2] = "2p4p8p 3s6s9s 4m7m 9m 5p 7p 1s 7s";
        hands[3] = "1p6p 4s8s 2m5m 8m 3p 6m 1s7s 9s 3m";
        MahjongGameState s = fixed(null, hands, "9m 9p 5s", 0, "5s");
        s.player(0).getMelds().add(MahjongMeld.of(MahjongMeldKind.PENG, "5m", 1));
        assertEquals(List.of("5m"), MahjongEngine.options(s, 0).getBuGang());
        assertTrue(MahjongEngine.options(s, 0).getAnGang().isEmpty());
        engine.act(s, 0, MahjongAction.gang("5m", null));
        assertEquals(MahjongMeldKind.BU_GANG, s.player(0).getMelds().get(0).getKind());
        assertEquals(0, MahjongTiles.count(s.player(0).getHand(), "5m"));
        assertEquals("5s", s.getDrawnTile());
        engine.act(s, 0, MahjongAction.hu());
        assertTrue(s.isFinished());
        assertEquals(List.of(9, -3, -3, -3), s.getSettlement().getDeltas(), "平胡 + 杠上开花 = 3 番");
    }

    @Test
    void gangShouldRejectInvalidCases()
    {
        String[] hands = lonelyHands("5m5m5m 1m2m3m 4p5p6p 7s8s9s 5s5s " + W, "9p9p 1p2p 4s5s 7m8m 3p6p 8s 2s5s");
        hands[2] = "2p4p8p 3s6s9s 4m7m 9m 5p 7p 1s 7s";
        hands[3] = "1p6p 4s8s 2m5m 8m 3p 6m 1s7s 9s 3m";
        MahjongGameState s = fixed(null, hands, "9m 9p 5s", 0, W);
        assertTrue(assertThrows(ServiceException.class, () -> engine.act(s, 0, MahjongAction.gang("5m", MahjongMeldKind.AN_GANG))).getMessage().contains("暗杠"));
        assertTrue(assertThrows(ServiceException.class, () -> engine.act(s, 0, MahjongAction.gang("5m", MahjongMeldKind.BU_GANG))).getMessage().contains("补杠"));
        assertTrue(assertThrows(ServiceException.class, () -> engine.act(s, 0, MahjongAction.gang(W, MahjongMeldKind.AN_GANG))).getMessage().contains("红中"));
        assertTrue(assertThrows(ServiceException.class, () -> engine.act(s, 0, MahjongAction.gang(null, null))).getMessage().contains("选择"));
        assertTrue(assertThrows(ServiceException.class, () -> engine.act(s, 1, MahjongAction.gang("9p", MahjongMeldKind.AN_GANG))).getMessage().contains("轮到"));
        // 明杠只能在 CLAIM 期
        assertTrue(assertThrows(ServiceException.class, () -> engine.act(s, 0, MahjongAction.gang("5m", MahjongMeldKind.MING_GANG))).getMessage().contains("明杠"));
    }

    // ==================== 胡牌限制 ====================

    @Test
    void huShouldRequireTurnDrawAndValidPattern()
    {
        String[] hands = lonelyHands("1m2m3m 4p5p6p 7s8s9s 1p1p1p 5s6s", "9p9p 1p2p 4s5s 7m8m 3p6p 8s 2s5s");
        hands[2] = "2p4p8p 3s6s9s 4m7m 9m 5p 7p 1s 7s";
        hands[3] = "1p6p 4s8s 2m5m 8m 3p 6m 1s7s 9s 3m";
        MahjongGameState s = fixed(null, hands, "9m 9p", 0, "6s");
        assertTrue(assertThrows(ServiceException.class, () -> engine.act(s, 0, MahjongAction.hu())).getMessage().contains("牌型"));
        assertFalse(MahjongEngine.options(s, 0).getCanHu(), "前端提示由服务端计算：不可胡");
        assertTrue(assertThrows(ServiceException.class, () -> engine.act(s, 1, MahjongAction.hu())).getMessage().contains("轮到"));
        // 伪造：客户端宣称胡牌但牌型不成立——服务端拒绝，不会结算
        assertEquals(MahjongPhase.DRAWN, s.getPhase());
        assertFalse(s.isFinished());
    }

    @Test
    void selfDrawHuShouldSettleThreeLosers()
    {
        String[] hands = lonelyHands(H0_FULL, "9p9p 1p2p 4s5s 7m8m 3p6p 8s 2s5s");
        hands[2] = "2p4p8p 3s6s9s 4m7m 9m 5p 7p 1s 7s";
        hands[3] = "1p6p 4s8s 2m5m 8m 3p 6m 1s7s 9s 3m";
        MahjongGameState s = fixed(null, hands, "9m 9p", 0, "5s");
        List<MahjongAudit> audits = engine.act(s, 0, MahjongAction.hu());
        assertTrue(s.isFinished());
        assertEquals(MahjongPhase.FINISHED, s.getPhase());
        assertEquals(0, s.getSettlement().getWinnerSeat());
        assertEquals(1, s.getSettlement().getTotalFan());
        assertEquals(1, s.getSettlement().getPerLoser());
        assertEquals(List.of(3, -1, -1, -1), s.getSettlement().getDeltas());
        assertEquals(0, s.getSettlement().getDeltas().stream().mapToInt(Integer::intValue).sum(), "总和恒为 0");
        assertEquals(3, s.player(0).getScore());
        assertEquals(-1, s.player(1).getScore());
        assertTrue(s.player(0).isWinner());
        assertEquals(0, s.getDeadline());
        assertEquals(List.of(MahjongEngine.AUDIT_HU, MahjongEngine.AUDIT_SETTLE), audits.stream().map(MahjongAudit::action).toList());
        assertTrue(assertThrows(ServiceException.class, () -> engine.act(s, 1, MahjongAction.pass())).getMessage().contains("结束"));
        assertTrue(engine.onTimeout(s).isEmpty());
        assertNull(MahjongEngine.pendingSeat(s));
    }

    @Test
    void settlementShouldUseBaseScoreAndFanTable()
    {
        MahjongRuleConfig rule = MahjongRuleConfig.defaults();
        rule.setBaseScore(3);
        rule.getFanTable().put("PING_HU", 2);
        String[] hands = lonelyHands("1m2m3m 4m5m6m 7m8m9m 1m1m1m 5m5m", "9p9p 1p2p 4s5s 7m8m 3p6p 8s 2s5s");
        hands[2] = "2p4p8p 3s6s9s 4m7m 9m 5p 7p 1s 7s";
        hands[3] = "1p6p 4s8s 2m5m 8m 3p 6m 1s7s 9s 3m";
        MahjongGameState s = fixed(rule, hands, "9m", 0, "5m");
        engine.act(s, 0, MahjongAction.hu());
        // 平胡 2 + 清一色 4 = 6 番，底分 3 → 每家 18
        assertEquals(6, s.getSettlement().getTotalFan());
        assertEquals(18, s.getSettlement().getPerLoser());
        assertEquals(List.of(54, -18, -18, -18), s.getSettlement().getDeltas());
    }

    @Test
    void kongScoreShouldApplyWhenEnabled()
    {
        MahjongRuleConfig rule = MahjongRuleConfig.defaults();
        rule.setEnableKongScore(true);
        String[] hands = lonelyHands("1m2m3m 4p5p6p 7s8s9s 5s5s", "9p9p 1p2p 4s5s 7m8m 3p6p 8s 2s5s");
        hands[2] = "2p4p8p 3s6s9s 4m7m 9m 5p 7p 1s 7s";
        hands[3] = "1p6p 4s8s 2m5m 8m 3p 6m 1s7s 9s 3m";
        MahjongGameState s = fixed(rule, hands, "9m", 0, "5s");
        s.player(0).getMelds().add(MahjongMeld.of(MahjongMeldKind.AN_GANG, "2p", null));
        engine.act(s, 0, MahjongAction.hu());
        // 自摸 +3、每副杠向三家各收 1：赢家 3+3=6，其余各 -2
        assertEquals(List.of(6, -2, -2, -2), s.getSettlement().getDeltas());

        MahjongRuleConfig off = MahjongRuleConfig.defaults();
        MahjongGameState s2 = fixed(off, hands, "9m", 0, "5s");
        s2.player(0).getMelds().add(MahjongMeld.of(MahjongMeldKind.AN_GANG, "2p", null));
        engine.act(s2, 0, MahjongAction.hu());
        assertEquals(List.of(3, -1, -1, -1), s2.getSettlement().getDeltas(), "默认不计杠分");
    }

    // ==================== 流局 / 海底 ====================

    @Test
    void emptyWallShouldEndInDrawGame()
    {
        String[] hands = lonelyHands("1m2m3m 4p5p6p 7s8s9s 1p1p1p 5s6s", "9p9p 1p2p 4s5s 7m8m 3p6p 8s 2s5s");
        hands[2] = "2p4p8p 3s6s9s 4m7m 9m 5p 7p 1s 7s";
        hands[3] = "1p6p 4s8s 2m5m 8m 3p 6m 1s7s 9s 3m";
        MahjongGameState s = fixed(null, hands, "", 0, "6s");
        List<MahjongAudit> audits = engine.act(s, 0, MahjongAction.discard("1m"));
        assertTrue(s.isFinished());
        assertTrue(s.getSettlement().isDraw());
        assertNull(s.getSettlement().getWinnerSeat());
        assertEquals(List.of(0, 0, 0, 0), s.getSettlement().getDeltas());
        assertTrue(s.getSettlement().getEndReason().contains("流局"));
        assertEquals(List.of(MahjongEngine.AUDIT_DISCARD, MahjongEngine.AUDIT_DRAW_GAME, MahjongEngine.AUDIT_SETTLE),
                audits.stream().map(MahjongAudit::action).toList());
        assertFalse(s.player(0).isWinner());
    }

    @Test
    void huOnLastTileShouldBeHaiDiLaoYue()
    {
        String[] hands = lonelyHands(H0_FULL, "9p9p 1p2p 4s5s 7m8m 3p6p 8s 2s5s");
        hands[2] = "2p4p8p 3s6s9s 4m7m 9m 5p 7p 1s 7s";
        hands[3] = "1p6p 4s8s 2m5m 8m 3p 6m 1s7s 9s 3m";
        MahjongGameState s = fixed(null, hands, "", 0, "5s");
        engine.act(s, 0, MahjongAction.hu());
        assertEquals(List.of(MahjongFan.PING_HU, MahjongFan.HAI_DI_LAO_YUE), s.getSettlement().getFans().stream()
                .map(MahjongFanItem::getCode).map(MahjongFan::valueOf).toList());
        assertEquals(0, s.getSettlement().getWallLeft());
    }

    // ==================== 超时 ====================

    @Test
    void timeoutOnDrawnShouldAutoDiscardUsefulTileNeverZhong()
    {
        String[] hands = lonelyHands("1m2m3m 4p5p6p 7s8s9s 1p1p1p " + W + " 9s", "9p9p 1p2p 4s5s 7m8m 3p6p 8s 2s5s");
        hands[2] = "2p4p8p 3s6s9s 4m7m 9m 5p 7p 1s 7s";
        hands[3] = "1p6p 4s8s 2m5m 8m 3p 6m 1s7s 9s 3m";
        MahjongGameState s = fixed(null, hands, "9m 9p", 0, "9s");
        List<MahjongAudit> audits = engine.onTimeout(s);
        assertEquals(List.of(MahjongEngine.AUDIT_DISCARD, MahjongEngine.AUDIT_DRAW), audits.stream().map(MahjongAudit::action).toList());
        assertTrue(audits.get(0).auto());
        assertFalse(audits.get(1).auto(), "下家摸牌是系统动作但非代跑");
        String discarded = s.player(0).getDiscards().get(0).getTile();
        assertFalse(discarded.equals(W));
        assertEquals(1, s.getTurnSeat(), "出牌后下家摸牌");
    }

    @Test
    void timeoutOnClaimShouldPassEveryone()
    {
        String[] hands = lonelyHands("5m 1m2m3m 4p5p6p 7s8s9s 1p1p1p 5s5s", "5m5m 1p2p 4s5s 7m8m 3p6p 8s 2s9s");
        hands[2] = "5m5m 2p4p8p 3s6s9s 4m7m 9m 5p 7p 1s";
        MahjongGameState s = fixed(null, hands, "9m 9p", 0, "5m");
        engine.act(s, 0, MahjongAction.discard("5m"));
        List<MahjongAudit> audits = engine.onTimeout(s);
        assertEquals(2, audits.stream().filter(a -> a.action().equals(MahjongEngine.AUDIT_PASS) && a.auto()).count());
        assertEquals(MahjongPhase.DRAWN, s.getPhase());
        assertEquals(1, s.getTurnSeat());
    }

    // ==================== 字牌 ====================

    @Test
    void honorsShouldBePengGangableButNeverChi()
    {
        MahjongRuleConfig rule = MahjongRuleConfig.defaults();
        rule.setIncludeHonors(true);
        String[] hands = lonelyHands("east 1m2m3m 4p5p6p 7s8s9s 1p1p1p 5s5s", "east east 1p2p 4s5s 7m8m 3p6p 8s 2s9s");
        hands[2] = "2p4p8p 3s6s9s 4m7m 9m 5p 7p 1s 7s";
        hands[3] = "bai bai bai 1p6p 4s8s 2m5m 8m 3p 6m 1s";
        MahjongGameState s = fixed(rule, hands, "9m 9p 5s", 0, "east");
        engine.act(s, 0, MahjongAction.discard("east"));
        assertEquals(List.of(1), s.getClaim().getPending());
        engine.act(s, 1, MahjongAction.peng("east"));
        assertEquals(MahjongMeldKind.PENG, s.player(1).getMelds().get(0).getKind());
        assertEquals("east", s.player(1).getMelds().get(0).getTile());
        engine.act(s, 1, MahjongAction.discard("1p"));
        assertFalse(MahjongTiles.count(s.player(0).getHand(), "bai") > 0);
        // 白板三家在手→明杠
        MahjongGameState s2 = fixed(rule, new String[] {"bai 1m2m3m 4p5p6p 7s8s9s 1p1p1p 5s5s",
                "9p9p 1p2p 4s5s 7m8m 3p6p 8s 2s5s", "2p4p8p 3s6s9s 4m7m 9m 5p 7p 1s 7s",
                "bai bai bai 1p6p 4s8s 2m5m 8m 3p 6m 1s"}, "9m 9p 5s", 0, "bai");
        engine.act(s2, 0, MahjongAction.discard("bai"));
        assertEquals(List.of(3), s2.getClaim().getPending());
        engine.act(s2, 3, MahjongAction.gang("bai", MahjongMeldKind.MING_GANG));
        assertEquals(MahjongMeldKind.MING_GANG, s2.player(3).getMelds().get(0).getKind());
    }

    @Test
    void closedHonorsPoolNeverContainsHonorTiles()
    {
        List<String> pool = MahjongTiles.buildPool(false);
        for (String honor : MahjongTiles.OPTIONAL_HONORS)
        {
            assertFalse(pool.contains(honor));
        }
        MahjongRuleConfig rule = MahjongRuleConfig.defaults();
        assertTrue(rule.poolKinds().contains("1m"));
        assertFalse(rule.poolKinds().contains("east"));
    }

    // ==================== 快照往返（断线重连） ====================

    @Test
    void snapshotRoundTripShouldPreservePlayableState() throws Exception
    {
        String[] hands = lonelyHands("5m 1m2m3m 4p5p6p 7s8s9s 1p1p1p 5s5s", "5m5m 1p2p 4s5s 7m8m 3p6p 8s 2s9s");
        hands[2] = "5m5m 2p4p8p 3s6s9s 4m7m 9m 5p 7p 1s";
        MahjongGameState s = fixed(null, hands, "9m 9p 5s", 0, "5m");
        engine.act(s, 0, MahjongAction.discard("5m"));
        ObjectMapper mapper = new ObjectMapper();
        String json = mapper.writeValueAsString(s);
        assertFalse(json.contains("\"random\""), "随机源不序列化");
        MahjongGameState restored = mapper.readValue(json, MahjongGameState.class);
        assertEquals(s.getPlayers().size(), restored.getPlayers().size());
        assertEquals(s.player(1).getHand(), restored.player(1).getHand());
        assertEquals(s.getWall(), restored.getWall());
        assertEquals(s.getPhase(), restored.getPhase());
        assertEquals(s.getClaim().getPending(), restored.getClaim().getPending());
        assertNotNull(restored.getRandom());
        // 恢复态继续动作与原态一致
        engine.act(s, 1, MahjongAction.pass());
        engine.act(s, 2, MahjongAction.pass());
        engine.act(restored, 1, MahjongAction.pass());
        engine.act(restored, 2, MahjongAction.pass());
        assertEquals(s.getTurnSeat(), restored.getTurnSeat());
        assertEquals(s.getDrawnTile(), restored.getDrawnTile());
        assertEquals(s.getWall(), restored.getWall());
    }

    // ==================== 机器人 ====================

    @Test
    void botShouldHuWhenPossibleAndNeverDiscardZhong()
    {
        String[] hands = lonelyHands(H0_FULL, "9p9p 1p2p 4s5s 7m8m 3p6p 8s 2s5s");
        hands[2] = "2p4p8p 3s6s9s 4m7m 9m 5p 7p 1s 7s";
        hands[3] = "1p6p 4s8s 2m5m 8m 3p 6m 1s7s 9s 3m";
        MahjongGameState s = fixed(null, hands, "9m 9p", 0, "5s");
        assertEquals(MahjongActionType.HU, MahjongBotBrain.decideTurn(s, 0).type());

        String[] zhongHands = lonelyHands("1m2m3m 4p5p6p 7s8s9s 1p1p " + W + " 9s 9m", "9p9p 1p2p 4s5s 7m8m 3p6p 8s 2s5s");
        zhongHands[2] = "2p4p8p 3s6s9s 4m7m 9m 5p 7p 1s 7s";
        zhongHands[3] = "1p6p 4s8s 2m5m 8m 3p 6m 1s7s 9s 3m";
        MahjongGameState z = fixed(null, zhongHands, "9m 9p", 0, "9m");
        MahjongAction decision = MahjongBotBrain.decideTurn(z, 0);
        assertEquals(MahjongActionType.DISCARD, decision.type());
        assertFalse(decision.tile().equals(W));
        // 保听优先：打出 9s 后听 1p/红中，打 9m 则听 1p/红中 + ... 取听张最多者，二者都保听时不得打出 1p/红中相关张
        MahjongOptionsVO o = MahjongEngine.options(z, 0);
        assertFalse(o.getTing().isEmpty());
        assertTrue(o.getTing().stream().anyMatch(t -> t.getDiscard().equals(decision.tile())), "机器人出牌应在保听列表内");

        String[] claimHands = lonelyHands("5m 1m2m3m 4p5p6p 7s8s9s 1p1p1p 5s5s", "5m5m5m 1p2p 4s5s 7m8m 3p6p 8s 2s9s");
        MahjongGameState c = fixed(null, claimHands, "9m 9p", 0, "5m");
        engine.act(c, 0, MahjongAction.discard("5m"));
        assertEquals(MahjongActionType.GANG, MahjongBotBrain.decideClaim(c, 1).type());
        String[] passHands = lonelyHands("5m 1m2m3m 4p5p6p 7s8s9s 1p1p1p 5s5s", "5m5m 2m3m4m 7m8m9m 1p2p3p 4s");
        MahjongGameState p = fixed(null, passHands, "9m 9p", 0, "5m");
        engine.act(p, 0, MahjongAction.discard("5m"));
        assertEquals(MahjongActionType.PASS, MahjongBotBrain.decideClaim(p, 1).type(), "顺子完整的牌不碰");
    }

    @Test
    void botShouldGangWhenPossible()
    {
        String[] hands = lonelyHands("5m5m5m5m 1m2m3m 4p5p6p 7s8s9s 5s", "9p9p 1p2p 4s5s 7m8m 3p6p 8s 2s5s");
        hands[2] = "2p4p8p 3s6s9s 4m7m 9m 5p 7p 1s 7s";
        hands[3] = "1p6p 4s8s 2m5m 8m 3p 6m 1s7s 9s 3m";
        MahjongGameState s = fixed(null, hands, "9m 9p 5s", 0, "5s");
        MahjongAction decision = MahjongBotBrain.decideTurn(s, 0);
        assertEquals(MahjongActionType.GANG, decision.type());
        assertEquals(MahjongMeldKind.AN_GANG, decision.gangKind());
        assertEquals("5m", decision.tile());
    }
}
