package com.lxq.cloud.module.game.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 狼人杀座位（role/death 列只在结算固化写入,供后台审计；进行中身份只活在 state_json）。
 *
 * @author lxq
 */
@Data
@TableName("game_werewolf_seat")
public class GameWerewolfSeat
{
    @TableId(type = IdType.AUTO)
    private Long id;

    private Long roomId;

    /** 座位号（0=房主） */
    private Integer seatNo;

    /** 座位用户（机器人为负虚拟 ID=-(seatNo+1)） */
    private Long userId;

    private Integer isBot;

    private String botLevel;

    /** 等待期准备标记（仅展示,满员房主即可开始） */
    private Integer ready;

    /** 最终身份（SETTLE 固化；WEREWOLF/SEER/WITCH/HUNTER/GUARD/VILLAGER） */
    private String role;

    /** 死亡天数（存活 0） */
    private Integer deathDay;

    /** 死因（WOLF_KILL/POISON/EXILE/SHOT；存活 NULL） */
    private String deathCause;

    private Integer isWinner;

    private Integer rematch;

    private LocalDateTime createTime;

    public static final Integer FLAG_YES = 1;

    public static final Integer FLAG_NO = 0;
}
