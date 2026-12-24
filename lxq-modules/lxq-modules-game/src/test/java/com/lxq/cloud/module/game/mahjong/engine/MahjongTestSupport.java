package com.lxq.cloud.module.game.mahjong.engine;

import com.lxq.cloud.module.game.mahjong.enums.MahjongPhase;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * 引擎测试夹具：紧凑牌谱解析 + 可控牌局状态（手牌/牌墙/当前座位/摸牌全部指定，便于确定性断言）。
 *
 * @author lxq
 */
final class MahjongTestSupport
{
    static final String W = MahjongTiles.ZHONG;

    private MahjongTestSupport()
    {
    }

    /** 解析 "1m2m3m 4p5p6p zhong east"（支持连写数牌） */
    static List<String> tiles(String text)
    {
        List<String> result = new ArrayList<>();
        if (text == null)
        {
            return result;
        }
        for (String item : text.trim().split("\\s+"))
        {
            if (item.isEmpty())
            {
                continue;
            }
            int i = 0;
            while (i < item.length())
            {
                if (item.startsWith(W, i))
                {
                    result.add(W);
                    i += W.length();
                }
                else if (i + 1 < item.length() && Character.isDigit(item.charAt(i)))
                {
                    result.add(item.substring(i, i + 2));
                    i += 2;
                }
                else
                {
                    result.add(item.substring(i));
                    i = item.length();
                }
            }
        }
        return result;
    }

    /** 构造固定牌局：hands[4] 为四家手牌（已含当前摸牌），wall 为牌墙（[0] 先摸，末尾为补牌端） */
    static MahjongGameState fixed(MahjongRuleConfig rule, String[] hands, String wall, int turnSeat, String drawnTile)
    {
        MahjongGameState s = new MahjongGameState();
        s.setRoomId(1L);
        s.setRule((rule == null ? MahjongRuleConfig.defaults() : rule).normalize());
        s.setRandom(new Random(42L));
        for (int seat = 0; seat < 4; seat++)
        {
            MahjongPlayerState p = new MahjongPlayerState();
            p.setSeatNo(seat);
            p.setUserId(101L + seat);
            p.setNickName("P" + (seat + 1));
            p.setHand(tiles(hands[seat]));
            MahjongTiles.sort(p.getHand());
            s.getPlayers().add(p);
        }
        s.setWall(tiles(wall));
        s.setTurnSeat(turnSeat);
        s.setTurnNo(1);
        s.setPhase(MahjongPhase.DRAWN);
        s.setDrawnTile(drawnTile);
        s.setAfterKong(false);
        s.setDeadline(System.currentTimeMillis() + 30_000L);
        return s;
    }

    /** 默认四家手牌：其余三家持有互不相干的孤张（各 13 张），确保不会误触发碰杠窗口 */
    static String[] lonelyHands(String h0, String h1)
    {
        return new String[] {h0, h1, "2p4p8p 3s6s9s 4m7m 9m 5p 7p 1s 7s", "1p6p 4s8s 2m5m 8m 3p 6m 1s7s 9s 3m"};
    }

    static List<MahjongEngine.MahjongSeatInit> seats()
    {
        List<MahjongEngine.MahjongSeatInit> seats = new ArrayList<>();
        for (int seat = 0; seat < 4; seat++)
        {
            seats.add(new MahjongEngine.MahjongSeatInit(101L + seat, false, "P" + (seat + 1)));
        }
        return seats;
    }
}
