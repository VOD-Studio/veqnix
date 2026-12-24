package com.lxq.cloud.module.game.werewolf.engine;

import com.lxq.cloud.module.game.werewolf.enums.WerewolfRole;
import com.lxq.common.core.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 板子配置单测：预设/规范化/非法组合拒绝。
 *
 * @author lxq
 */
class WerewolfRuleConfigTest
{
    @Test
    void presetsShouldCoverSixToTwelve()
    {
        for (int count = 6; count <= 12; count++)
        {
            WerewolfRuleConfig rule = WerewolfRuleConfig.preset(count);
            assertEquals(count, rule.getPlayerCount());
            assertEquals(count, rule.getWolfCount() + rule.godRoles().size() + rule.villagerCount());
            assertTrue(rule.getWolfCount() * 2 < count);
            assertTrue(rule.villagerCount() >= 0);
            assertFalse(rule.summary().isEmpty());
        }
    }

    @Test
    void unsupportedCountIsRejected()
    {
        assertThrows(ServiceException.class, () -> WerewolfRuleConfig.preset(5));
        assertThrows(ServiceException.class, () -> WerewolfRuleConfig.preset(13));
    }

    @Test
    void tooManyWolvesIsRejected()
    {
        WerewolfRuleConfig rule = new WerewolfRuleConfig();
        rule.setPlayerCount(6);
        rule.setWolfCount(3);
        rule.setSeer(false);
        rule.setWitch(false);
        rule.setHunter(false);
        rule.setGuard(false);
        assertThrows(ServiceException.class, rule::normalize);
    }

    @Test
    void fullGodBoardLeavesZeroVillagers()
    {
        // 6 人 2 狼 + 4 神恰好排满(平民 0)是合法板子
        WerewolfRuleConfig rule = new WerewolfRuleConfig();
        rule.setPlayerCount(6);
        rule.setWolfCount(2);
        rule.setSeer(true);
        rule.setWitch(true);
        rule.setHunter(true);
        rule.setGuard(true);
        rule.normalize();
        assertEquals(0, rule.villagerCount());
    }

    @Test
    void timeoutClampedToLegalRange()
    {
        WerewolfRuleConfig rule = new WerewolfRuleConfig();
        rule.setPlayerCount(9);
        rule.setNightSeconds(1);
        rule.setSpeechSeconds(9999);
        rule.normalize();
        assertEquals(10, rule.getNightSeconds());
        assertEquals(180, rule.getSpeechSeconds());
    }

    @Test
    void nightActionOrderIsGuardSeerWitch()
    {
        WerewolfRuleConfig rule = WerewolfRuleConfig.preset(12);
        assertEquals(WerewolfRole.GUARD, rule.godRoles().get(0));
        assertEquals(WerewolfRole.SEER, rule.godRoles().get(1));
        assertEquals(WerewolfRole.WITCH, rule.godRoles().get(2));
        assertTrue(rule.godRoles().contains(WerewolfRole.HUNTER));
    }
}
