package com.lxq.cloud.module.game.mahjong.engine;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.lxq.cloud.module.game.mahjong.enums.MahjongFan;
import com.lxq.common.core.exception.ServiceException;
import lombok.Data;

import java.io.Serializable;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 红中麻将规则配置（RuleConfig）：创建房间时按此落 game_mahjong_room.rule_json，
 * 开局后不可修改；房间页/大厅卡片/结算页如实展示全部字段，不隐藏规则差异。
 *
 * <p>番值唯一来源是 {@link #fanTable}，引擎计分一律 {@link #fan(MahjongFan)} 取值，不散落魔数。
 *
 * @author lxq
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class MahjongRuleConfig implements Serializable
{
    private static final long serialVersionUID = 1L;

    /** 是否加入东南西北发白 6 种字牌（关=112 张，开=136 张；红中恒 4 张） */
    private boolean includeHonors = false;

    /** 红中作万能牌/赖子参与胡牌 */
    private boolean zhongAsWild = true;

    /** 兼容旧客户端的只读规则，红中始终不可打出 */
    private boolean zhongCanDiscard = false;

    /** 仅自摸，关闭后允许点炮胡 */
    private boolean onlySelfDraw = true;

    /** 是否允许吃牌（仅下家） */
    private boolean enableChi = false;

    /** 允许手中有红中的玩家胡他人的弃牌，仅在开启点炮胡时有效。 */
    private boolean allowDiscardHuWithZhong = false;

    /** 底分：自摸时其余三家各付 底分 × 总番数 */
    private int baseScore = 1;

    /** 番数表：MahjongFan 名称 → 番值（缺项回落枚举默认值） */
    private Map<String, Integer> fanTable = defaultFanTable();

    /** 杠分开关（默认不计；开启=结算时每副杠向其余三家各收 kongScore） */
    private boolean enableKongScore = false;

    /** 每副杠的单家分值 */
    private int kongScore = 1;

    /** 人数（本期固定 4） */
    private int playerCount = 4;

    public static MahjongRuleConfig defaults()
    {
        return new MahjongRuleConfig();
    }

    public static Map<String, Integer> defaultFanTable()
    {
        Map<String, Integer> table = new LinkedHashMap<>();
        for (MahjongFan fan : MahjongFan.values())
        {
            table.put(fan.name(), fan.getDefaultFan());
        }
        return table;
    }

    /** 取番值（表内缺项或非法回落枚举默认值） */
    public int fan(MahjongFan fan)
    {
        Integer value = fanTable == null ? null : fanTable.get(fan.name());
        return value == null || value < 0 ? fan.getDefaultFan() : value;
    }

    /** 牌池总张数 */
    public int poolSize()
    {
        return includeHonors ? MahjongTiles.HONOR_POOL_SIZE : MahjongTiles.BASE_POOL_SIZE;
    }

    /** 牌池中出现的牌种（去重有序） */
    public java.util.List<String> poolKinds()
    {
        return MahjongTiles.poolKinds(includeHonors);
    }

    /**
     * 规范化：越界值收敛到合法区间、番数表补齐缺项、固定红中规则并清除无效联动选项。
     * 非法组合直接拒绝（人数非 4）。
     */
    public MahjongRuleConfig normalize()
    {
        if (playerCount != 4)
        {
            throw new ServiceException("红中麻将本期仅支持 4 人局");
        }
        zhongCanDiscard = false;
        zhongAsWild = true;
        allowDiscardHuWithZhong = !onlySelfDraw && allowDiscardHuWithZhong;
        baseScore = clamp(baseScore, 1, 100);
        kongScore = clamp(kongScore, 0, 100);
        Map<String, Integer> table = defaultFanTable();
        if (fanTable != null)
        {
            for (MahjongFan fan : MahjongFan.values())
            {
                Integer value = fanTable.get(fan.name());
                if (value != null && value >= 0)
                {
                    table.put(fan.name(), Math.min(value, 100));
                }
            }
        }
        fanTable = table;
        return this;
    }

    /** 一行摘要（房间卡片/等待页） */
    public String summary()
    {
        return (includeHonors ? "含字牌 " + MahjongTiles.HONOR_POOL_SIZE + " 张" : "数牌加红中 " + MahjongTiles.BASE_POOL_SIZE + " 张")
                + " · 红中" + (zhongAsWild ? "赖子" : "普通牌")
                + (zhongCanDiscard ? "可打出" : "不可打出")
                + (onlySelfDraw ? " · 仅自摸" : allowDiscardHuWithZhong ? " · 可点炮胡（含红中）" : " · 无红中可点炮胡")
                + (enableChi ? " · 可吃" : " · 无吃") + " · 底分 " + baseScore
                + (enableKongScore ? " · 杠分 " + kongScore : " · 不计杠分");
    }

    private static int clamp(int value, int min, int max)
    {
        return Math.max(min, Math.min(max, value));
    }
}
