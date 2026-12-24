package com.lxq.cloud.module.game.werewolf.engine;

import com.lxq.cloud.module.game.werewolf.enums.WerewolfRole;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Data;

import java.io.Serializable;

/**
 * 座位状态（角色是最高机密：任何接口不得直出他人角色；狼人同伴互见由 ViewBuilder 定向放开）。
 *
 * @author lxq
 */
@Data
public class WerewolfPlayerState implements Serializable
{
    private static final long serialVersionUID = 1L;

    private int seatNo;

    private long userId;

    private boolean bot;

    private String nickName;

    /** 身份（开局随机分配；只在终局或定向脱敏中出现） */
    private WerewolfRole role;

    private boolean alive = true;

    /** 死亡天数（1=第一夜/第一天；存活为 0） */
    private int deathDay;

    /** 死因（WOLF_KILL/POISON/EXILE/SHOT；存活 null） */
    private String deathCause;

    /** 守卫专用：上一夜守护的座位（-1=未守/空守；禁止连续两晚同一人） */
    private int lastGuardedSeat = -1;

    /** 女巫专用：解药是否已用 */
    private boolean witchSaveUsed;

    /** 女巫专用：毒药是否已用 */
    private boolean witchPoisonUsed;

    /** 派生便捷方法（不入序列化——宪法坑：派生 getter 必须 @JsonIgnore） */
    @JsonIgnore
    public boolean isWolf()
    {
        return role != null && role.isWolf();
    }
}
