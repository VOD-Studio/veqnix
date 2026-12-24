package com.lxq.cloud.module.game.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 狼人杀动作审计（detailJson 可能含机密,门户时间线按查看者身份脱敏）。
 *
 * @author lxq
 */
@Data
@TableName("game_werewolf_move")
public class GameWerewolfMove
{
    @TableId(type = IdType.AUTO)
    private Long id;

    private Long roomId;

    /** 天数（审计分组） */
    private Integer dayNo;

    /** 房内动作序号（从 1 递增） */
    private Integer moveNo;

    /** 动作座位（系统动作 NULL） */
    private Integer seatNo;

    private Long userId;

    /** START/GUARD/WOLF_KILL/WOLF_CHAT/SEER/WITCH_SAVE/WITCH_POISON/WITCH_SKIP/DAWN/
     *  SPEECH/VOTE/EXILE/EXILE_TIE/HUNT/SETTLE */
    private String action;

    private String detailJson;

    /** 1=自动动作（超时代打/机器人） */
    private Integer autoFlag;

    private LocalDateTime createTime;
}
