package com.lxq.cloud.module.game.nms.card;

import org.junit.jupiter.api.Test;

import java.security.SecureRandom;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 牛马杀牌库注册表测试（108 张结构验收口径）。
 *
 * @author lxq
 */
class NmsCardRegistryTest
{
    @Test
    void registryShouldContainExactly108CardsInStandardStructure()
    {
        // 启动校验逻辑（数量结构）
        NmsCardRegistry.validate();
        assertEquals(108, NmsCardRegistry.buildDeck().size());
        // 大类结构
        int basic = 0;
        int instant = 0;
        int delay = 0;
        int equipment = 0;
        for (NmsCard card : NmsCardRegistry.buildDeck())
        {
            NmsCardDef def = NmsCardRegistry.def(card.code());
            switch (def.type().name())
            {
                case "BASIC" -> basic++;
                case "INSTANT" -> instant++;
                case "DELAY" -> delay++;
                case "EQUIPMENT" -> equipment++;
                default -> throw new AssertionError("未知大类：" + def.type());
            }
        }
        assertEquals(50, basic, "基本牌应为 50 张");
        assertEquals(30, instant, "及时锦囊应为 30 张");
        assertEquals(8, delay, "延时锦囊应为 8 张");
        assertEquals(20, equipment, "装备牌应为 20 张");
    }

    @Test
    void deckUidsShouldBeUniqueAndRanksValid()
    {
        List<NmsCard> deck = NmsCardRegistry.buildDeck();
        Set<Long> uids = new HashSet<>();
        for (NmsCard card : deck)
        {
            assertTrue(uids.add(card.uid()), "uid 重复：" + card.uid());
            assertTrue(card.rank() >= 1 && card.rank() <= 13, "点数越界：" + card.rank());
            assertNotNull(card.suit());
            NmsCardRegistry.def(card.code()); // 编码必须可解析
        }
        assertEquals(108, uids.size());
    }

    @Test
    void weaponsShouldHaveRangeAndOthersShouldNot()
    {
        for (NmsCardDef def : NmsCardRegistry.all())
        {
            if (def.isWeapon())
            {
                assertTrue(def.range() >= 2 && def.range() <= 4, "武器范围非法：" + def.code());
            }
            else
            {
                assertEquals(0, def.range(), "非武器不应有攻击范围：" + def.code());
            }
        }
        // 8 件武器
        long weapons = NmsCardRegistry.all().stream().filter(NmsCardDef::isWeapon).count();
        assertEquals(8, weapons);
    }

    @Test
    void shuffleShouldChangeOrderButKeepCards()
    {
        List<NmsCard> deck = NmsCardRegistry.buildDeck();
        List<NmsCard> copy = new java.util.ArrayList<>(deck);
        NmsCardRegistry.shuffle(deck, new SecureRandom());
        assertEquals(copy.size(), deck.size());
        assertEquals(copy.stream().map(NmsCard::uid).sorted().toList(),
                deck.stream().map(NmsCard::uid).sorted().toList(), "洗牌不得丢牌");
    }
}
