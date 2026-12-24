package com.lxq.cloud.module.game.mahjong.engine;

import com.lxq.cloud.module.game.mahjong.enums.MahjongFan;
import com.lxq.cloud.module.game.mahjong.enums.MahjongMeldKind;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 带赖子的胡牌判定/番型/听牌测试（含随机样本与"枚举红中替换"暴力法交叉验证）。
 *
 * @author lxq
 */
class MahjongHandParserTest
{
    private static final String W = MahjongTiles.ZHONG;

    private final MahjongRuleConfig rule = MahjongRuleConfig.defaults();

    // ==================== 红中替将/顺/刻 ====================

    @Test
    void plainPingHuWithoutWild()
    {
        List<String> hand = tiles("1m2m3m 4p5p6p 7s8s9s 1p1p1p 5s5s");
        assertTrue(MahjongHandParser.canHu(hand, null, W));
        assertEquals(MahjongFan.PING_HU, MahjongHandParser.shape(hand, null, W, rule));
    }

    @Test
    void wildAsPair()
    {
        List<String> hand = tiles("1m2m3m 4p5p6p 7s8s9s 1p1p1p " + W + W);
        assertTrue(MahjongHandParser.canHu(hand, null, W));
        assertEquals(MahjongFan.PING_HU, MahjongHandParser.shape(hand, null, W, rule));
    }

    @Test
    void wildInsideSequence()
    {
        List<String> hand = tiles("1m2m" + W + " 4p5p6p 7s8s9s 1p1p1p 5s5s");
        assertTrue(MahjongHandParser.canHu(hand, null, W));
        assertEquals(MahjongFan.PING_HU, MahjongHandParser.shape(hand, null, W, rule));
    }

    @Test
    void wildInsideTripletGivesPengPeng()
    {
        List<String> hand = tiles("1m1m1m 4p4p" + W + " 7s7s7s 1p1p1p 5s5s");
        assertTrue(MahjongHandParser.canHu(hand, null, W));
        assertEquals(MahjongFan.PENG_PENG, MahjongHandParser.shape(hand, null, W, rule));
    }

    @Test
    void wildPairPlusWildTriplet()
    {
        List<String> hand = tiles("1m1m1m 4p4p" + W + " 7s7s7s 1p1p1p " + W);
        assertFalse(MahjongHandParser.canHu(hand, null, W), "单红中不能当将");
        List<String> ok = tiles("1m1m1m 4p4p" + W + " 7s7s7s 1p1p1p " + W + W);
        assertTrue(MahjongHandParser.canHu(ok, null, W));
    }

    @Test
    void sevenPairsWithWild()
    {
        List<String> hand = tiles("1m1m 2m2m 3m3m 4m4m 5m5m 6m6m 7m " + W);
        assertTrue(MahjongHandParser.canHu(hand, null, W));
        assertEquals(MahjongFan.QI_DUI, MahjongHandParser.shape(hand, null, W, rule));
    }

    @Test
    void sevenPairsAllowsFourOfAKindAsTwoPairs()
    {
        List<String> hand = tiles("1m1m1m1m 2m2m 3m3m 4m4m 5m5m 6m6m");
        assertTrue(MahjongHandParser.canHu(hand, null, W));
        assertEquals(MahjongFan.QI_DUI, MahjongHandParser.shape(hand, null, W, rule));
    }

    @Test
    void sevenPairsWithMeldIsRejected()
    {
        List<String> hand = tiles("1m1m1m1m 2m2m 3m3m 4m4m 5m5m 6m6m");
        // 14 张但带一副碰：张数不是 14-3，直接不成立
        assertFalse(MahjongHandParser.canHu(hand, List.of(MahjongMeld.of(MahjongMeldKind.PENG, "9s", 0)), W));
    }

    @Test
    void notHuCases()
    {
        assertFalse(MahjongHandParser.canHu(tiles("1m2m3m 4p5p6p 7s8s9s 1p1p1p 5s6s"), null, W));
        assertFalse(MahjongHandParser.canHu(tiles("1m2m3m 4p5p6p 7s8s9s 1p1p1p 5s"), null, W), "13 张不胡");
        assertFalse(MahjongHandParser.canHu(tiles("1m2m4m 4p5p6p 7s8s9s 1p1p1p 5s6s"), null, W), "单红中补不了两个缺口");
        assertTrue(MahjongHandParser.canHu(tiles("1m2m3m 4p5p6p 7s8s9s 1p1p1p 5s5s"), null, null), "无赖子口径仍应胡（本例不依赖赖子）");
        assertFalse(MahjongHandParser.canHu(tiles("1m2m" + W + " 4p5p6p 7s8s9s 1p1p1p 5s5s"), null, null), "关闭赖子后红中不补顺");
    }

    @Test
    void huWithMeldsNeedsFourteenMinusThreeTimesMelds()
    {
        List<MahjongMeld> melds = List.of(MahjongMeld.of(MahjongMeldKind.PENG, "1p", 2));
        assertTrue(MahjongHandParser.canHu(tiles("1m2m3m 4p5p6p 7s8s9s 5s5s"), melds, W));
        assertFalse(MahjongHandParser.canHu(tiles("1m2m3m 4p5p6p 7s8s9s 5s"), melds, W));
        List<MahjongMeld> two = List.of(MahjongMeld.of(MahjongMeldKind.MING_GANG, "1p", 2),
                MahjongMeld.of(MahjongMeldKind.AN_GANG, "2p", null));
        assertTrue(MahjongHandParser.canHu(tiles("1m2m3m 7s8s9s 5s5s"), two, W));
    }

    // ==================== 番型 ====================

    @Test
    void qingYiSeStacksWithShape()
    {
        List<String> hand = tiles("1m2m3m 4m5m6m 7m8m9m 1m1m1m 5m5m");
        List<MahjongFanItem> fans = MahjongHandParser.fans(hand, List.of(), rule, false, false);
        assertEquals(List.of(MahjongFan.PING_HU, MahjongFan.QING_YI_SE), codes(fans));
        assertEquals(5, fans.stream().mapToInt(MahjongFanItem::getFan).sum());
        // 红中不破色；其它字牌破色
        assertTrue(MahjongHandParser.isQingYiSe(tiles("1m2m3m 4m5m6m 7m8m9m 1m1m1m " + W + W), List.of(), W));
        assertFalse(MahjongHandParser.isQingYiSe(tiles("1m2m3m 4m5m6m 7m8m9m 1m1m1m east east"), List.of(), W));
        assertFalse(MahjongHandParser.isQingYiSe(tiles("1m2m3m 4m5m6p 7m8m9m 1m1m1m 5m5m"), List.of(), W));
    }

    @Test
    void contextFansStack()
    {
        List<String> hand = tiles("1m2m3m 4p5p6p 7s8s9s 1p1p1p 5s5s");
        List<MahjongFanItem> fans = MahjongHandParser.fans(hand, List.of(), rule, true, true);
        assertEquals(List.of(MahjongFan.PING_HU, MahjongFan.GANG_SHANG_KAI, MahjongFan.HAI_DI_LAO_YUE), codes(fans));
        assertEquals(5, fans.stream().mapToInt(MahjongFanItem::getFan).sum());
        assertTrue(MahjongHandParser.fans(tiles("1m2m4m 4p5p6p 7s8s9s 1p1p1p 5s6s"), List.of(), rule, true, true).isEmpty());
    }

    @Test
    void fanValuesComeFromRuleTable()
    {
        MahjongRuleConfig custom = MahjongRuleConfig.defaults();
        custom.getFanTable().put("PING_HU", 5);
        custom.getFanTable().put("QING_YI_SE", 10);
        List<MahjongFanItem> fans = MahjongHandParser.fans(tiles("1m2m3m 4m5m6m 7m8m9m 1m1m1m 5m5m"), List.of(), custom, false, false);
        assertEquals(15, fans.stream().mapToInt(MahjongFanItem::getFan).sum());
    }

    @Test
    void pengPengBeatsPingHuWhenBothDecomposable()
    {
        // 1m1m1m 2m2m2m 3m3m3m 既可视为三刻，也可拆顺；按番值取碰碰胡
        List<String> hand = tiles("1m1m1m 2m2m2m 3m3m3m 4p4p4p 5s5s");
        assertEquals(MahjongFan.PENG_PENG, MahjongHandParser.shape(hand, null, W, rule));
    }

    // ==================== 听牌 ====================

    @Test
    void waitsShouldIncludeWildAndRejectWrongSize()
    {
        List<String> ting = tiles("1m2m3m 4p5p6p 7s8s9s 1p1p1p 5s");
        assertEquals(List.of("5s", W), MahjongHandParser.waits(ting, List.of(), rule));
        assertTrue(MahjongHandParser.waits(tiles("1m2m3m 4p5p6p 7s8s9s 1p1p1p 5s5s"), List.of(), rule).isEmpty(), "14 张不是听牌态");
        // 开字牌后字牌进牌种但并不成胡
        MahjongRuleConfig honors = MahjongRuleConfig.defaults();
        honors.setIncludeHonors(true);
        assertEquals(List.of("5s", W), MahjongHandParser.waits(ting, List.of(), honors));
    }

    // ==================== 暴力法交叉验证 ====================

    @Test
    void randomHandsShouldMatchBruteForce()
    {
        Random random = new Random(20261216L);
        int huCount = 0;
        int checked = 0;
        for (int i = 0; i < 500; i++)
        {
            boolean honors = random.nextBoolean();
            int melds = i % 5 == 0 ? 1 : 0;
            List<String> hand = biasedHand(random, honors, melds);
            if (MahjongTiles.count(hand, W) > 3)
            {
                continue;
            }
            boolean expected = bruteHu(hand, melds);
            List<MahjongMeld> meldList = melds == 0 ? null
                    : List.of(MahjongMeld.of(MahjongMeldKind.PENG, "9s", 0));
            assertEquals(expected, MahjongHandParser.canHu(hand, meldList, W), () -> "hand=" + hand + " melds=" + melds);
            checked++;
            if (expected)
            {
                huCount++;
            }
        }
        assertTrue(checked > 400, "样本数 " + checked);
        assertTrue(huCount >= 80, "随机样本中应有足够胡牌案例才有交叉验证意义，实际 " + huCount);
    }

    /** 以完整牌型为底：随机把 0~2 张换成红中、再随机换 0~2 张为牌池任意牌，保证相当比例仍为胡牌 */
    static List<String> biasedHand(Random random, boolean honors, int meldCount)
    {
        int[] used = new int[MahjongTiles.KINDS];
        List<String> hand = new ArrayList<>();
        List<String> kinds = MahjongTiles.poolKinds(honors);
        boolean sevenPairs = meldCount == 0 && random.nextInt(5) == 0;
        int guard = 0;
        if (sevenPairs)
        {
            while (hand.size() < 14 && guard++ < 500)
            {
                String kind = kinds.get(random.nextInt(kinds.size()));
                int index = MahjongTiles.indexOf(kind);
                if (!kind.equals(W) && used[index] + 2 <= 4)
                {
                    used[index] += 2;
                    hand.add(kind);
                    hand.add(kind);
                }
            }
        }
        else
        {
            int meldsNeeded = 4 - meldCount;
            int built = 0;
            while (built < meldsNeeded && guard++ < 500)
            {
                if (random.nextBoolean())
                {
                    String kind = kinds.get(random.nextInt(kinds.size()));
                    int index = MahjongTiles.indexOf(kind);
                    if (kind.equals(W) || used[index] + 3 > 4)
                    {
                        continue;
                    }
                    used[index] += 3;
                    for (int k = 0; k < 3; k++)
                    {
                        hand.add(kind);
                    }
                }
                else
                {
                    String suit = MahjongTiles.SUITS.get(random.nextInt(3));
                    int start = random.nextInt(7) + 1;
                    boolean ok = true;
                    for (int n = start; n < start + 3 && ok; n++)
                    {
                        int index = MahjongTiles.indexOf(n + suit);
                        if (used[index] + 1 > 4)
                        {
                            ok = false;
                        }
                    }
                    if (!ok)
                    {
                        continue;
                    }
                    for (int n = start; n < start + 3; n++)
                    {
                        used[MahjongTiles.indexOf(n + suit)]++;
                        hand.add(n + suit);
                    }
                }
                built++;
            }
            while (hand.size() < 14 - 3 * meldCount && guard++ < 1000)
            {
                String kind = kinds.get(random.nextInt(kinds.size()));
                int index = MahjongTiles.indexOf(kind);
                if (!kind.equals(W) && used[index] + 2 <= 4)
                {
                    used[index] += 2;
                    hand.add(kind);
                    hand.add(kind);
                }
            }
        }
        int replace = random.nextInt(3);
        for (int k = 0; k < replace && !hand.isEmpty(); k++)
        {
            hand.remove(random.nextInt(hand.size()));
            hand.add(W);
        }
        int swap = random.nextInt(3);
        for (int k = 0; k < swap && !hand.isEmpty(); k++)
        {
            hand.remove(random.nextInt(hand.size()));
            hand.add(kinds.get(random.nextInt(kinds.size())));
        }
        return hand;
    }

    /** 暴力法：枚举红中替换的每一种牌种组合，用无赖子判定 */
    static boolean bruteHu(List<String> hand, int meldCount)
    {
        List<String> rest = new ArrayList<>();
        int wilds = 0;
        for (String tile : hand)
        {
            if (tile.equals(W))
            {
                wilds++;
            }
            else
            {
                rest.add(tile);
            }
        }
        return assign(rest, wilds, 0, meldCount);
    }

    private static boolean assign(List<String> rest, int wilds, int kindFrom, int meldCount)
    {
        if (wilds == 0)
        {
            int[] counts = MahjongTiles.counts(rest);
            return MahjongHandParser.standardHu(counts, 0, true) || MahjongHandParser.sevenPairs(counts, 0, meldCount);
        }
        for (int kind = kindFrom; kind < MahjongTiles.KINDS; kind++)
        {
            rest.add(MahjongTiles.codeAt(kind));
            boolean hit = assign(rest, wilds - 1, kind, meldCount);
            rest.remove(rest.size() - 1);
            if (hit)
            {
                return true;
            }
        }
        return false;
    }

    // ==================== 工具 ====================

    private static List<String> tiles(String text)
    {
        List<String> result = new ArrayList<>();
        for (String item : text.trim().split("\\s+"))
        {
            if (!item.isEmpty())
            {
                // 支持 "1m1m1m" 连写
                for (int i = 0; i < item.length(); )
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
        }
        return result;
    }

    private static List<MahjongFan> codes(List<MahjongFanItem> fans)
    {
        return fans.stream().map(fan -> MahjongFan.valueOf(fan.getCode())).toList();
    }

    @Test
    void tileHelperParsesCompactNotation()
    {
        assertEquals(List.of("1m", "1m", "1m", W, "east", "9s"), tiles("1m1m1m " + W + " east 9s"));
        assertNull(MahjongHandParser.shape(tiles("1m2m3m 4p5p6p 7s8s9s 1p1p1p 5s6s"), null, W, rule));
    }
}
