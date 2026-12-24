package com.lxq.cloud.module.game.werewolf.enums;

/**
 * 狼人杀角色（身份只在开局随机分配后进入 state_json；任何接口不得直出他人角色）。
 *
 * @author lxq
 */
public enum WerewolfRole
{
    WEREWOLF("狼人", "夜晚与同伴共同击杀一名玩家"),

    SEER("预言家", "每晚可查验一名玩家的阵营"),

    WITCH("女巫", "拥有一瓶解药与一瓶毒药，同一晚只能使用其中一瓶"),

    HUNTER("猎人", "被狼人击杀或被放逐出局时可开枪带走一名玩家（被毒杀无法开枪）"),

    GUARD("守卫", "每晚可守护一名玩家使其免受狼人击杀，不能连续两晚守护同一人"),

    VILLAGER("平民", "无特殊技能，白天靠发言与投票放逐狼人");

    private final String displayName;

    private final String description;

    WerewolfRole(String displayName, String description)
    {
        this.displayName = displayName;
        this.description = description;
    }

    public String getDisplayName()
    {
        return displayName;
    }

    public String getDescription()
    {
        return description;
    }

    /** 阵营：狼人归 WOLF，其余皆 GOOD（好人胜利条件=狼人全部出局） */
    public WerewolfCamp camp()
    {
        return this == WEREWOLF ? WerewolfCamp.WOLF : WerewolfCamp.GOOD;
    }

    public boolean isWolf()
    {
        return this == WEREWOLF;
    }
}
