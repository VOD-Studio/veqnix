package com.lxq.cloud.module.game.werewolf.engine;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.lxq.cloud.module.game.werewolf.enums.WerewolfRole;
import com.lxq.common.core.exception.ServiceException;
import lombok.Data;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/**
 * 狼人杀板子配置（创建房间时按此落 game_werewolf_room.rule_json，开局后不可改）。
 *
 * <p>字段全部可空：为空时按人数档位取预设板子（见 {@link #preset(int)}）；显式给出的字段
 * 经 {@link #normalize()} 校验合法性（狼人数/神职组合/总数对齐人数），非法组合直接拒绝。
 * 各步时限（夜晚/发言/投票秒数）也落在本配置里随房固化。
 *
 * @author lxq
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class WerewolfRuleConfig implements Serializable
{
    private static final long serialVersionUID = 1L;

    /** 人数（6~12） */
    private Integer playerCount;

    /** 狼人数（≥1 且两倍狼数 < 总人数，否则开局即满足狼胜条件） */
    private Integer wolfCount;

    /** 预言家 */
    private Boolean seer;

    /** 女巫 */
    private Boolean witch;

    /** 猎人 */
    private Boolean hunter;

    /** 守卫 */
    private Boolean guard;

    /** 女巫能否自救（默认可） */
    private Boolean witchSelfSave;

    /** 夜晚每步行动时限（秒） */
    private Integer nightSeconds;

    /** 白天每人发言时限（秒） */
    private Integer speechSeconds;

    /** 投票时限（秒） */
    private Integer voteSeconds;

    public static WerewolfRuleConfig defaults()
    {
        return preset(9);
    }

    /**
     * 按人数取预设板子（缺省配置时使用；经典配置）：
     * 6人=2狼预女2民；7人=2狼预女猎2民；8人=3狼预女猎2民；9人=3狼预女猎3民；
     * 10人=3狼预女猎守3民；11人=4狼预女猎守3民；12人=4狼预女猎守4民。
     */
    /** 按人数取预设（含默认时限；不做 normalize——normalize 也依赖本方法，避免互相递归） */
    private static WerewolfRuleConfig presetRaw(int count)
    {
        WerewolfRuleConfig rule = new WerewolfRuleConfig();
        rule.setPlayerCount(count);
        switch (count)
        {
            case 6 -> {
                rule.setWolfCount(2);
                rule.setSeer(true);
                rule.setWitch(true);
                rule.setHunter(false);
                rule.setGuard(false);
            }
            case 7 -> {
                rule.setWolfCount(2);
                rule.setSeer(true);
                rule.setWitch(true);
                rule.setHunter(true);
                rule.setGuard(false);
            }
            case 8 -> {
                rule.setWolfCount(3);
                rule.setSeer(true);
                rule.setWitch(true);
                rule.setHunter(true);
                rule.setGuard(false);
            }
            case 9 -> {
                rule.setWolfCount(3);
                rule.setSeer(true);
                rule.setWitch(true);
                rule.setHunter(true);
                rule.setGuard(false);
            }
            case 10 -> {
                rule.setWolfCount(3);
                rule.setSeer(true);
                rule.setWitch(true);
                rule.setHunter(true);
                rule.setGuard(true);
            }
            case 11 -> {
                rule.setWolfCount(4);
                rule.setSeer(true);
                rule.setWitch(true);
                rule.setHunter(true);
                rule.setGuard(true);
            }
            case 12 -> {
                rule.setWolfCount(4);
                rule.setSeer(true);
                rule.setWitch(true);
                rule.setHunter(true);
                rule.setGuard(true);
            }
            default -> throw new ServiceException("狼人杀支持 6~12 人局");
        }
        rule.setWitchSelfSave(true);
        rule.setNightSeconds(25);
        rule.setSpeechSeconds(30);
        rule.setVoteSeconds(20);
        return rule;
    }

    /** 按人数取预设并规范化（外部入口） */
    public static WerewolfRuleConfig preset(int count)
    {
        return presetRaw(count).normalize();
    }

    /** 规范化：空字段按人数档位补预设，显式字段做合法性校验，时限收敛到 10~180 秒 */
    public WerewolfRuleConfig normalize()
    {
        if (playerCount == null)
        {
            playerCount = 9;
        }
        if (playerCount < 6 || playerCount > 12)
        {
            throw new ServiceException("狼人杀支持 6~12 人局");
        }
        WerewolfRuleConfig preset = presetRaw(playerCount);
        if (wolfCount == null)
        {
            wolfCount = preset.getWolfCount();
        }
        if (seer == null)
        {
            seer = preset.getSeer();
        }
        if (witch == null)
        {
            witch = preset.getWitch();
        }
        if (hunter == null)
        {
            hunter = preset.getHunter();
        }
        if (guard == null)
        {
            guard = preset.getGuard();
        }
        if (witchSelfSave == null)
        {
            witchSelfSave = true;
        }
        if (wolfCount < 1 || wolfCount * 2 >= playerCount)
        {
            throw new ServiceException("狼人数不合法：须 ≥1 且两倍狼数小于总人数");
        }
        int godCount = 0;
        for (Boolean flag : List.of(seer, witch, hunter, guard))
        {
            if (Boolean.TRUE.equals(flag))
            {
                godCount++;
            }
        }
        if (godCount + wolfCount > playerCount)
        {
            throw new ServiceException("角色总数超过人数：请减少神职或调整狼人数");
        }
        nightSeconds = clamp(nightSeconds, 25);
        speechSeconds = clamp(speechSeconds, 30);
        voteSeconds = clamp(voteSeconds, 20);
        return this;
    }

    /** 神职角色清单（开局发牌用；顺序=夜晚行动顺序：守卫→预言家→女巫→猎人不开夜刀） */
    public List<WerewolfRole> godRoles()
    {
        List<WerewolfRole> roles = new ArrayList<>();
        if (Boolean.TRUE.equals(guard))
        {
            roles.add(WerewolfRole.GUARD);
        }
        if (Boolean.TRUE.equals(seer))
        {
            roles.add(WerewolfRole.SEER);
        }
        if (Boolean.TRUE.equals(witch))
        {
            roles.add(WerewolfRole.WITCH);
        }
        if (Boolean.TRUE.equals(hunter))
        {
            roles.add(WerewolfRole.HUNTER);
        }
        return roles;
    }

    /** 一行摘要（房间卡片/等待页/创建弹窗如实展示） */
    public String summary()
    {
        return playerCount + "人局 · " + wolfCount + "狼 · "
                + joinGods() + " · 平民 " + villagerCount() + " · "
                + "夜" + nightSeconds + "s/言" + speechSeconds + "s/票" + voteSeconds + "s"
                + (Boolean.TRUE.equals(witchSelfSave) ? " · 女巫可自救" : " · 女巫不可自救");
    }

    private String joinGods()
    {
        List<String> names = new ArrayList<>();
        for (WerewolfRole role : godRoles())
        {
            names.add(role.getDisplayName());
        }
        return names.isEmpty() ? "无神职" : String.join("、", names);
    }

    /** 平民数 = 人数 - 狼 - 神职（normalize 已保证 ≥0） */
    public int villagerCount()
    {
        return playerCount - wolfCount - godRoles().size();
    }

    private static int clamp(Integer value, int fallback)
    {
        if (value == null)
        {
            return fallback;
        }
        return Math.max(10, Math.min(180, value));
    }
}
