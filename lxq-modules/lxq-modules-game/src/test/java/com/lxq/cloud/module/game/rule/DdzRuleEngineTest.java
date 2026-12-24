package com.lxq.cloud.module.game.rule;

import com.lxq.common.core.exception.ServiceException;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 斗地主规则引擎单测：牌编码/发牌/牌型解析/压制判定/提示（纯函数，不起 Spring）。
 *
 * @author lxq
 */
class DdzRuleEngineTest
{
    // 牌 id 构造：rank 3~15、花色 0~3；一副 deck0，两副 deck1
    private static int c(int rank, int suit)
    {
        return (rank - 3) * 4 + suit;
    }

    private static int c2(int rank, int suit)
    {
        return DdzRuleEngine.CARDS_PER_DECK + c(rank, suit);
    }

    private static final int SMALL = 52;

    private static final int BIG = 53;

    private static final int SMALL2 = 106;

    private static final int BIG2 = 107;

    private DdzCombo parse(List<Integer> cards)
    {
        return DdzRuleEngine.parse(cards, cards.stream().anyMatch(x -> x >= 54) ? 4 : 3);
    }

    // ==================== 编码 ====================

    @Test
    void rankAndDisplay()
    {
        assertEquals(3, DdzRuleEngine.rankOf(c(3, 0)));
        assertEquals(14, DdzRuleEngine.rankOf(c(14, 3)));
        assertEquals(15, DdzRuleEngine.rankOf(c(15, 0)));
        assertEquals(16, DdzRuleEngine.rankOf(SMALL));
        assertEquals(17, DdzRuleEngine.rankOf(BIG));
        assertEquals(1, DdzRuleEngine.deckOf(c2(3, 0)));
        assertEquals("♠A", DdzRuleEngine.displayOf(c(14, 3)));
        assertEquals("小王", DdzRuleEngine.displayOf(SMALL));
        assertEquals("大王", DdzRuleEngine.displayOf(BIG2));
    }

    @Test
    void dealTotals()
    {
        DdzRuleEngine.DdzDeal deal3 = DdzRuleEngine.deal(3);
        assertEquals(3, deal3.hands().size());
        assertEquals(17, deal3.hands().get(0).size());
        assertEquals(3, deal3.bottom().size());
        DdzRuleEngine.DdzDeal deal4 = DdzRuleEngine.deal(4);
        assertEquals(4, deal4.hands().size());
        assertEquals(25, deal4.hands().get(0).size());
        assertEquals(8, deal4.bottom().size());
        // 发牌不重复：3 人 54 张、4 人 108 张全覆盖
        assertEquals(54, deal3.bottom().size()
                + deal3.hands().stream().mapToInt(List::size).sum());
        assertEquals(108, deal4.bottom().size()
                + deal4.hands().stream().mapToInt(List::size).sum());
        assertEquals(108, java.util.stream.Stream.concat(
                        deal4.bottom().stream(),
                        deal4.hands().stream().flatMap(List::stream))
                .distinct().count());
    }

    // ==================== 解析：基础牌型 ====================

    @Test
    void parseBasicTypes()
    {
        assertEquals(DdzCardType.SINGLE, parse(List.of(c(3, 0))).type());
        assertEquals(DdzCardType.PAIR, parse(List.of(c(10, 1), c(10, 3))).type());
        assertEquals(DdzCardType.TRIO, parse(List.of(c(7, 0), c(7, 1), c(7, 2))).type());
        // 三带一：翅膀可以是王
        assertEquals(DdzCardType.TRIO_ONE, parse(List.of(c(7, 0), c(7, 1), c(7, 2), BIG)).type());
        assertEquals(7, parse(List.of(c(7, 0), c(7, 1), c(7, 2), BIG)).mainRank());
        // 三带二
        assertEquals(DdzCardType.TRIO_PAIR, parse(List.of(c(7, 0), c(7, 1), c(7, 2), c(9, 0), c(9, 2))).type());
        // 炸弹与四个2炸弹
        assertEquals(DdzCardType.BOMB, parse(List.of(c(5, 0), c(5, 1), c(5, 2), c(5, 3))).type());
        assertEquals(15, parse(List.of(c(15, 0), c(15, 1), c(15, 2), c(15, 3))).mainRank());
        // 王炸 / 超级王炸 / 一对小王（普通对子）
        assertEquals(DdzCardType.ROCKET, parse(List.of(SMALL, BIG)).type());
        assertEquals(DdzCardType.ROCKET_SUPER, parse(List.of(SMALL, BIG, SMALL2, BIG2)).type());
        assertEquals(DdzCardType.PAIR, parse(List.of(SMALL, SMALL2)).type());
        assertEquals(DdzCardType.PAIR, parse(List.of(BIG, BIG2)).type());
    }

    @Test
    void parseStraights()
    {
        // 3~7 顺子
        DdzCombo straight = parse(List.of(c(3, 0), c(4, 1), c(5, 2), c(6, 3), c(7, 0)));
        assertEquals(DdzCardType.STRAIGHT, straight.type());
        assertEquals(7, straight.mainRank());
        assertEquals(5, straight.bodyCount());
        // 最长 12 连顺（3~A）
        assertEquals(DdzCardType.STRAIGHT, parse(java.util.stream.IntStream.range(3, 15)
                .mapToObj(r -> c(r, 0)).toList()).type());
        // 两副牌顺子每点仍恰一张（重复点不成顺）
        assertThrows(ServiceException.class, () -> parse(List.of(
                c(3, 0), c(3, 1), c(4, 0), c(5, 0), c(6, 0), c(7, 0))));
        // 顺子不能含 2 / 王
        assertThrows(ServiceException.class, () -> parse(List.of(
                c(11, 0), c(12, 0), c(13, 0), c(14, 0), c(15, 0))));
        assertThrows(ServiceException.class, () -> parse(List.of(
                c(10, 0), c(11, 0), c(12, 0), c(13, 0), c(14, 0), BIG)));
        // 4 张不成顺
        assertThrows(ServiceException.class, () -> parse(List.of(
                c(3, 0), c(4, 0), c(5, 0), c(6, 0))));
    }

    @Test
    void parsePairStraightsAndPlanes()
    {
        // 连对 334455
        DdzCombo pairs = parse(List.of(c(3, 0), c(3, 1), c(4, 0), c(4, 1), c(5, 0), c(5, 1)));
        assertEquals(DdzCardType.PAIR_STRAIGHT, pairs.type());
        assertEquals(3, pairs.bodyCount());
        // 两连对不成（至少 3 连对）
        assertThrows(ServiceException.class, () -> parse(List.of(
                c(3, 0), c(3, 1), c(4, 0), c(4, 1))));
        // 纯飞机 333444
        DdzCombo plane = parse(List.of(c(3, 0), c(3, 1), c(3, 2),
                c(4, 0), c(4, 1), c(4, 2)));
        assertEquals(DdzCardType.PLANE, plane.type());
        assertEquals(2, plane.bodyCount());
        // 飞机带单翅：333444 + 5,6
        assertEquals(DdzCardType.PLANE_ONE, parse(List.of(c(3, 0), c(3, 1), c(3, 2),
                c(4, 0), c(4, 1), c(4, 2), c(5, 0), c(6, 0))).type());
        // 飞机带对翅：333444 + 55,66
        assertEquals(DdzCardType.PLANE_PAIR, parse(List.of(c(3, 0), c(3, 1), c(3, 2),
                c(4, 0), c(4, 1), c(4, 2), c(5, 0), c(5, 1), c(6, 0), c(6, 1))).type());
        // 机身不能含 2：222333444555（2 不进机身）→ 解析失败
        assertThrows(ServiceException.class, () -> parse(List.of(
                c(15, 0), c(15, 1), c(15, 2), c(15, 3), c2(15, 0),
                c(3, 0), c(3, 1), c(3, 2), c(4, 0), c(4, 1), c(4, 2),
                c(5, 0), c(5, 1), c(5, 2), c(6, 0), c(6, 1), c(6, 2))));
        // 两副牌：33334444 优先解析为飞机带单翅（333444 + 3,4）
        DdzCombo wings = parse(List.of(c(3, 0), c(3, 1), c(3, 2), c(3, 3),
                c(4, 0), c(4, 1), c(4, 2), c(4, 3)));
        assertEquals(DdzCardType.PLANE_ONE, wings.type());
        assertEquals(2, wings.bodyCount());
    }

    @Test
    void parseFourTwoAndEightBomb()
    {
        // 四带二单（翅膀可同点成对拆带）
        assertEquals(DdzCardType.FOUR_TWO_SINGLE, parse(List.of(
                c(8, 0), c(8, 1), c(8, 2), c(8, 3), c(5, 0), c(5, 1))).type());
        // 四个2带两单
        assertEquals(DdzCardType.FOUR_TWO_SINGLE, parse(List.of(
                c(15, 0), c(15, 1), c(15, 2), c(15, 3), c(5, 0), c(6, 0))).type());
        // 四带两对（两副牌：4444 + 5566）
        assertEquals(DdzCardType.FOUR_TWO_PAIR, parse(List.of(
                c(4, 0), c(4, 1), c(4, 2), c(4, 3),
                c(5, 0), c(5, 1), c(6, 0), c(6, 1))).type());
        // 两副牌八张炸弹
        DdzCombo eight = parse(List.of(c(9, 0), c(9, 1), c(9, 2), c(9, 3),
                c2(9, 0), c2(9, 1), c2(9, 2), c2(9, 3)));
        assertEquals(DdzCardType.EIGHT_BOMB, eight.type());
        // 一副牌出 8 张同点不可能（只有 4 张）；5~7 张同点非法
        assertThrows(ServiceException.class, () -> parse(List.of(
                c(3, 0), c(3, 1), c(3, 2), c(3, 3), c(4, 0))));
        // 3 王非法
        assertThrows(ServiceException.class, () -> parse(List.of(SMALL, BIG, SMALL2)));
    }

    // ==================== 压制判定 ====================

    @Test
    void beatsMatrix()
    {
        DdzCombo single3 = parse(List.of(c(3, 0)));
        DdzCombo singleA = parse(List.of(c(14, 0)));
        DdzCombo pair3 = parse(List.of(c(3, 0), c(3, 1)));
        DdzCombo bomb5 = parse(List.of(c(5, 0), c(5, 1), c(5, 2), c(5, 3)));
        DdzCombo bomb2s = parse(List.of(c(15, 0), c(15, 1), c(15, 2), c(15, 3)));
        DdzCombo eight9 = parse(List.of(c(9, 0), c(9, 1), c(9, 2), c(9, 3),
                c2(9, 0), c2(9, 1), c2(9, 2), c2(9, 3)));
        DdzCombo rocket = parse(List.of(SMALL, BIG));
        DdzCombo superRocket = parse(List.of(SMALL, BIG, SMALL2, BIG2));
        DdzCombo straight5 = parse(List.of(c(3, 0), c(4, 0), c(5, 0), c(6, 0), c(7, 0)));
        DdzCombo straight5b = parse(List.of(c(4, 0), c(5, 0), c(6, 0), c(7, 0), c(8, 0)));
        DdzCombo straight6 = parse(List.of(c(3, 0), c(4, 0), c(5, 0), c(6, 0), c(7, 0), c(8, 0)));
        DdzCombo trioOne7 = parse(List.of(c(7, 0), c(7, 1), c(7, 2), c(3, 0)));
        DdzCombo trioOne8 = parse(List.of(c(8, 0), c(8, 1), c(8, 2), c(3, 0)));

        assertTrue(DdzRuleEngine.beats(singleA, single3));
        assertFalse(DdzRuleEngine.beats(single3, singleA));
        assertFalse(DdzRuleEngine.beats(pair3, single3));        // 类型不同不可压
        assertTrue(DdzRuleEngine.beats(bomb5, singleA));         // 炸弹压普通
        assertTrue(DdzRuleEngine.beats(bomb2s, bomb5));          // 炸弹比点数（四个2最大）
        assertFalse(DdzRuleEngine.beats(bomb5, bomb2s));
        assertTrue(DdzRuleEngine.beats(eight9, bomb2s));         // 八张炸弹压任意四张炸弹
        assertFalse(DdzRuleEngine.beats(bomb2s, eight9));
        assertTrue(DdzRuleEngine.beats(rocket, eight9));         // 王炸压八张炸弹
        assertTrue(DdzRuleEngine.beats(superRocket, rocket));    // 超级王炸压王炸
        assertFalse(DdzRuleEngine.beats(rocket, superRocket));
        assertTrue(DdzRuleEngine.beats(straight5b, straight5));  // 同长顺子比最高点
        assertFalse(DdzRuleEngine.beats(straight6, straight5));  // 长度不同不可压
        assertTrue(DdzRuleEngine.beats(trioOne8, trioOne7));
        assertFalse(DdzRuleEngine.beats(straight5, trioOne7));   // 跨型不可压
    }

    // ==================== 提示 ====================

    @Test
    void hintBasics()
    {
        // 首出：最小单张
        List<Integer> hand = List.of(c(3, 0), c(3, 1), c(7, 0), c(7, 1), c(7, 2), BIG);
        assertEquals(List.of(c(3, 0)), DdzRuleEngine.hint(hand, null));

        // 压单张 5：给单张 7（不给炸弹/对）
        DdzCombo single5 = parse(List.of(c(5, 0)));
        List<Integer> hint = DdzRuleEngine.hint(hand, single5);
        assertEquals(List.of(c(7, 0)), hint);

        // 压对 8：手牌无对可压 → 提示炸弹 7777
        List<Integer> hand2 = List.of(c(3, 0), c(7, 0), c(7, 1), c(7, 2), c(7, 3), SMALL);
        DdzCombo pair8 = parse(List.of(c(8, 0), c(8, 1)));
        List<Integer> bombHint = DdzRuleEngine.hint(hand2, pair8);
        assertNotNull(bombHint);
        assertEquals(DdzCardType.BOMB, DdzRuleEngine.parse(bombHint, 3).type());

        // 无牌可压（含无炸弹无王炸）→ null
        List<Integer> hand3 = List.of(c(3, 0), c(4, 0), SMALL);
        DdzCombo pairA = parse(List.of(c(14, 0), c(14, 1)));
        assertNull(DdzRuleEngine.hint(hand3, pairA));
        assertFalse(DdzRuleEngine.existsPlay(hand3, pairA));

        // 王炸在手 → 万能压
        List<Integer> hand4 = List.of(c(3, 0), SMALL, BIG);
        List<Integer> rocketHint = DdzRuleEngine.hint(hand4, pairA);
        assertEquals(DdzCardType.ROCKET, DdzRuleEngine.parse(rocketHint, 3).type());
        // 王炸压不过超级王炸之外的…普通王炸无法压超级王炸
        DdzCombo lastRocket = parse(List.of(SMALL2, BIG2));
        assertNull(DdzRuleEngine.hint(hand4, lastRocket));
        // 四王在手可压一切
        List<Integer> hand5 = List.of(c(3, 0), SMALL, BIG, SMALL2, BIG2);
        assertEquals(DdzCardType.ROCKET_SUPER, DdzRuleEngine.parse(
                DdzRuleEngine.hint(hand5, lastRocket), 4).type());
    }

    @Test
    void hintStraightsAndPlanes()
    {
        // 顺子提示：压 34567 → 45678
        List<Integer> hand = List.of(c(4, 0), c(5, 0), c(6, 0), c(7, 0), c(8, 0), c(9, 0));
        DdzCombo straight5 = parse(List.of(c(3, 0), c(4, 1), c(5, 1), c(6, 1), c(7, 1)));
        List<Integer> hint = DdzRuleEngine.hint(hand, straight5);
        assertEquals(DdzCardType.STRAIGHT, DdzRuleEngine.parse(hint, 3).type());
        assertEquals(5, hint.size());

        // 飞机提示：333444555 压 333444
        List<Integer> hand2 = List.of(c(3, 0), c(3, 1), c(3, 2), c(4, 0), c(4, 1), c(4, 2),
                c(5, 0), c(5, 1), c(5, 2), c(10, 0));
        DdzCombo plane2 = parse(List.of(c(3, 0), c(3, 1), c(3, 2), c(4, 0), c(4, 1), c(4, 2)));
        List<Integer> planeHint = DdzRuleEngine.hint(hand2, plane2);
        assertEquals(DdzCardType.PLANE, DdzRuleEngine.parse(planeHint, 3).type());
    }

    // ==================== 回放一致性 ====================

    @Test
    void hintResultAlwaysBeatsLast()
    {
        // 提示结果必须真的压得过上一手（存在性判定的自洽性）
        List<Integer> hand = List.of(c(3, 0), c(3, 1), c(3, 2), c(3, 3),
                c(9, 0), c(9, 1), c(10, 0), c(11, 0), c(12, 0), c(13, 0), c(14, 0), SMALL);
        DdzCombo last = parse(List.of(c(10, 0), c(10, 1)));
        List<Integer> hint = DdzRuleEngine.hint(hand, last);
        assertNotNull(hint);
        assertTrue(DdzRuleEngine.beats(DdzRuleEngine.parse(hint, 3), last));
        // 手牌是真子集
        assertTrue(new java.util.HashSet<>(hand).containsAll(hint));
    }
}
