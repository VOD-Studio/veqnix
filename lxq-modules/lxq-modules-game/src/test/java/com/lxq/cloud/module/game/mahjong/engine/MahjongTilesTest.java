package com.lxq.cloud.module.game.mahjong.engine;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 牌池与牌编码测试：112/136 张、红中恒 4 张、关字牌时牌池不出现字牌。
 *
 * @author lxq
 */
class MahjongTilesTest
{
    @Test
    void poolWithoutHonorsShouldBe112WithFourZhong()
    {
        List<String> pool = MahjongTiles.buildPool(false);
        assertEquals(112, pool.size());
        assertEquals(4, MahjongTiles.count(pool, MahjongTiles.ZHONG));
        for (String suit : MahjongTiles.SUITS)
        {
            for (int number = 1; number <= 9; number++)
            {
                assertEquals(4, MahjongTiles.count(pool, number + suit), number + suit);
            }
        }
        for (String honor : MahjongTiles.OPTIONAL_HONORS)
        {
            assertEquals(0, MahjongTiles.count(pool, honor), "关字牌时不应出现 " + honor);
        }
        assertEquals(112, MahjongRuleConfig.defaults().poolSize());
    }

    @Test
    void poolWithHonorsShouldBe136()
    {
        List<String> pool = MahjongTiles.buildPool(true);
        assertEquals(136, pool.size());
        assertEquals(4, MahjongTiles.count(pool, MahjongTiles.ZHONG));
        for (String honor : MahjongTiles.OPTIONAL_HONORS)
        {
            assertEquals(4, MahjongTiles.count(pool, honor), honor);
        }
        MahjongRuleConfig rule = MahjongRuleConfig.defaults();
        rule.setIncludeHonors(true);
        assertEquals(136, rule.poolSize());
        assertEquals(34, rule.poolKinds().size());
        assertEquals(28, MahjongRuleConfig.defaults().poolKinds().size());
    }

    @Test
    void indexOfAndLabelShouldRoundTrip()
    {
        assertEquals(0, MahjongTiles.indexOf("1m"));
        assertEquals(8, MahjongTiles.indexOf("9m"));
        assertEquals(9, MahjongTiles.indexOf("1p"));
        assertEquals(17, MahjongTiles.indexOf("9p"));
        assertEquals(18, MahjongTiles.indexOf("1s"));
        assertEquals(26, MahjongTiles.indexOf("9s"));
        assertEquals(27, MahjongTiles.indexOf("east"));
        assertEquals(31, MahjongTiles.ZHONG_INDEX);
        assertEquals(31, MahjongTiles.indexOf("zhong"));
        assertEquals(33, MahjongTiles.indexOf("bai"));
        assertEquals(-1, MahjongTiles.indexOf("x"));
        assertEquals(-1, MahjongTiles.indexOf("0m"));
        for (int index = 0; index < MahjongTiles.KINDS; index++)
        {
            assertEquals(index, MahjongTiles.indexOf(MahjongTiles.codeAt(index)));
        }
        assertEquals("一万", MahjongTiles.label("1m"));
        assertEquals("九筒", MahjongTiles.label("9p"));
        assertEquals("五条", MahjongTiles.label("5s"));
        assertEquals("红中", MahjongTiles.label("zhong"));
        assertEquals("东风", MahjongTiles.label("east"));
        assertEquals("白板", MahjongTiles.label("bai"));
        assertTrue(MahjongTiles.isHonor("fa"));
        assertFalse(MahjongTiles.isHonor("1s"));
        assertEquals("m", MahjongTiles.suitOf("3m"));
        assertEquals(7, MahjongTiles.numberOf("7p"));
    }

    @Test
    void ruleNormalizeShouldClampAndFillFanTable()
    {
        MahjongRuleConfig rule = new MahjongRuleConfig();
        rule.setBaseScore(999);
        rule.setKongScore(-5);
        rule.setEnableChi(true);
        rule.setOnlySelfDraw(false);
        rule.setFanTable(new java.util.HashMap<>(java.util.Map.of("PING_HU", 7)));
        rule.normalize();
        assertEquals(100, rule.getBaseScore());
        assertEquals(0, rule.getKongScore());
        assertTrue(rule.isEnableChi());
        assertFalse(rule.isOnlySelfDraw());
        assertEquals(7, rule.fan(com.lxq.cloud.module.game.mahjong.enums.MahjongFan.PING_HU));
        assertEquals(2, rule.fan(com.lxq.cloud.module.game.mahjong.enums.MahjongFan.PENG_PENG), "缺项回落默认");
        assertTrue(rule.summary().contains("112"));
        rule.setIncludeHonors(true);
        assertTrue(rule.summary().contains("136"));
    }

    @Test
    void sortAndDistinctShouldFollowIndexOrder()
    {
        List<String> tiles = new java.util.ArrayList<>(List.of("9s", "1m", "zhong", "1m", "east", "5p"));
        MahjongTiles.sort(tiles);
        assertEquals(List.of("1m", "1m", "5p", "9s", "east", "zhong"), tiles);
        assertEquals(List.of("1m", "5p", "9s", "east", "zhong"), MahjongTiles.distinctSorted(tiles));
        assertEquals(new HashSet<>(tiles).size(), MahjongTiles.distinctSorted(tiles).size());
    }
}
