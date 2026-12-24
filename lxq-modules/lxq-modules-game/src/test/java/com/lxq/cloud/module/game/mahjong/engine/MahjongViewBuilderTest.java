package com.lxq.cloud.module.game.mahjong.engine;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.game.vo.MahjongSeatVO;
import com.lxq.cloud.module.game.vo.MahjongStateVO;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static com.lxq.cloud.module.game.mahjong.engine.MahjongTestSupport.fixed;
import static com.lxq.cloud.module.game.mahjong.engine.MahjongTestSupport.lonelyHands;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 视图脱敏测试：他人手牌不出接口、听牌提示仅本人、终局全员亮牌、机器人文案。
 *
 * @author lxq
 */
class MahjongViewBuilderTest
{
    private final MahjongEngine engine = new MahjongEngine(30);

    @Test
    void viewerShouldOnlySeeOwnHand()
    {
        String[] hands = lonelyHands("1m2m3m 4p5p6p 7s8s9s 1p1p1p 5s5s", "bai bai 1p2p 4s5s 7m8m 3p6p 8s 2s5s");
        hands[2] = "2p4p8p 3s6s9s 4m7m 9m 5p 7p 1s 7s";
        hands[3] = "1p6p 4s8s 2m5m 8m 3p 6m 1s7s 9s 3m";
        MahjongRuleConfig rule = MahjongRuleConfig.defaults();
        rule.setIncludeHonors(true);
        MahjongGameState s = fixed(rule, hands, "9m 9p", 0, "5s");
        List<MahjongSeatVO> bases = new ArrayList<>();
        for (int seat = 0; seat < 4; seat++)
        {
            MahjongSeatVO base = new MahjongSeatVO();
            base.setSeatNo(seat);
            base.setUserId(101L + seat);
            base.setNickName("昵称" + seat);
            base.setReady(1);
            bases.add(base);
        }
        MahjongStateVO mine = MahjongViewBuilder.forState(1L, "M1", "PLAYING", s, bases, 0);
        assertEquals(14, mine.getMyHand().size());
        assertEquals(s.player(0).getHand(), mine.getMyHand());
        assertEquals(0, mine.getMySeat());
        assertTrue(mine.getMyTurn());
        assertNotNull(mine.getMyOptions());
        assertEquals(2, mine.getWallCount());
        assertEquals(136, mine.getPoolSize());
        assertEquals(101L, mine.getOwnerId(), "房主=0 号位用户");
        for (int seat = 1; seat < 4; seat++)
        {
            assertNull(mine.getSeats().get(seat).getHand(), "他人手牌必须为 null");
            assertEquals(13, s.player(seat).getHand().size(), "夹具 seat " + seat + " 应为 13 张: " + s.player(seat).getHand());
            assertEquals(13, mine.getSeats().get(seat).getHandCount(), "seat " + seat);
        }
        assertEquals("昵称1", mine.getSeats().get(1).getNickName());
        assertTrue(mine.getSeats().get(0).getIsDealer());
        assertFalse(mine.getSeats().get(1).getIsDealer());
        // 序列化后整份快照不含座位 1 独有的白板
        try
        {
            String json = new ObjectMapper().writeValueAsString(mine);
            assertFalse(json.contains("bai"), "他人手牌泄露到快照");
            assertFalse(json.contains("\"random\""));
        }
        catch (Exception exception)
        {
            throw new IllegalStateException(exception);
        }
        // 其他视角：看不到我的手牌与听牌提示
        MahjongStateVO other = MahjongViewBuilder.forState(1L, "M1", "PLAYING", s, bases, 1);
        assertNull(other.getSeats().get(0).getHand());
        assertEquals(s.player(1).getHand(), other.getMyHand());
        assertFalse(other.getMyTurn());
        assertTrue(other.getMyOptions().getTing().isEmpty());
        // 非成员视角：无手牌
        MahjongStateVO stranger = MahjongViewBuilder.forState(1L, "M1", "PLAYING", s, bases, -1);
        assertNull(stranger.getMyHand());
        assertEquals(-1, stranger.getMySeat());
        assertNull(stranger.getMyOptions());
    }

    @Test
    void finishedStateShouldRevealAllHandsInOver()
    {
        String[] hands = lonelyHands("1m2m3m 4p5p6p 7s8s9s 1p1p1p 5s5s", "9p9p 1p2p 4s5s 7m8m 3p6p 8s 2s5s");
        hands[2] = "2p4p8p 3s6s9s 4m7m 9m 5p 7p 1s 7s";
        hands[3] = "1p6p 4s8s 2m5m 8m 3p 6m 1s7s 9s";
        MahjongGameState s = fixed(null, hands, "9m 9p", 0, "5s");
        engine.act(s, 0, MahjongAction.hu());
        List<MahjongSeatVO> bases = new ArrayList<>();
        for (int seat = 0; seat < 4; seat++)
        {
            MahjongSeatVO base = new MahjongSeatVO();
            base.setSeatNo(seat);
            bases.add(base);
        }
        MahjongStateVO vo = MahjongViewBuilder.forState(1L, "M1", "SETTLED", s, bases, 2);
        assertNotNull(vo.getOver());
        assertEquals(0, vo.getOver().getWinnerSeat());
        assertEquals("P1", vo.getOver().getWinnerName());
        assertEquals(List.of(3, -1, -1, -1), vo.getOver().getDeltas());
        for (MahjongSeatVO seat : vo.getOver().getSeats())
        {
            assertNotNull(seat.getHand(), "终局全员亮牌");
        }
        assertEquals(13, vo.getOver().getSeats().get(1).getHand().size());
        assertEquals(-1, vo.getSeats().get(2).getScore());
        assertNull(vo.getDeadline());
        assertNull(vo.getCurrentSeat());
        assertEquals("FINISHED", vo.getPhase());
    }

    @Test
    void claimViewShouldHideResponseContent()
    {
        String[] hands = lonelyHands("5m 1m2m3m 4p5p6p 7s8s9s 1p1p1p 5s5s", "5m5m 1p2p 4s5s 7m8m 3p6p 8s 2s9s");
        hands[2] = "5m5m 2p4p8p 3s6s9s 4m7m 9m 5p 7p 1s";
        MahjongGameState s = fixed(null, hands, "9m 9p", 0, "5m");
        engine.act(s, 0, MahjongAction.discard("5m"));
        engine.act(s, 2, MahjongAction.pass());
        List<MahjongSeatVO> bases = new ArrayList<>();
        for (int seat = 0; seat < 4; seat++)
        {
            MahjongSeatVO base = new MahjongSeatVO();
            base.setSeatNo(seat);
            bases.add(base);
        }
        MahjongStateVO vo = MahjongViewBuilder.forState(1L, "M1", "PLAYING", s, bases, 3);
        assertEquals(Boolean.TRUE, vo.getClaimOpen());
        assertTrue(vo.getClaimPending().isEmpty(), "无关座位不得看到谁在待表态名单");
        assertEquals("CLAIM", vo.getPhase());
        assertNull(vo.getCurrentSeat(), "CLAIM 期不向他人透出首个待表态者");
        assertFalse(vo.getMyTurn());
        assertEquals(0, vo.getLastDiscardSeat());
        assertEquals("5m", vo.getLastDiscard().getTile());
        assertFalse(vo.getLastDiscard().getClaimed());
        assertEquals(1, vo.getSeats().get(0).getDiscards().size());
        // 待表态的本人只看到自己；已表态的本人不再待表态
        MahjongStateVO pending = MahjongViewBuilder.forState(1L, "M1", "PLAYING", s, bases, 1);
        assertEquals(List.of(1), pending.getClaimPending());
        assertEquals(1, pending.getCurrentSeat());
        assertTrue(pending.getMyTurn());
        MahjongStateVO passed = MahjongViewBuilder.forState(1L, "M1", "PLAYING", s, bases, 2);
        assertTrue(passed.getClaimPending().isEmpty());
        assertFalse(passed.getMyTurn());
        String json = new ObjectMapper().valueToTree(vo).toString();
        assertFalse(json.contains("RESPOND_"), "不泄露表态内容键名");
        assertFalse(json.contains("\"PASS\""), "不泄露谁过了");
        assertFalse(json.contains("responses"), "不泄露应答表");
    }

    @Test
    void botNameFallback()
    {
        assertEquals("AI·南风", MahjongViewBuilder.botName(1));
        assertEquals("玩家3", MahjongEngine.displayName(null, 2, false));
        assertEquals("张三", MahjongEngine.displayName("张三", 2, false));
    }
}
