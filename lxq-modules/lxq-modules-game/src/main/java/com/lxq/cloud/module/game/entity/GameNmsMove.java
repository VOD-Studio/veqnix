package com.lxq.cloud.module.game.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 牛马杀动作审计日志（进行中只记公开行为摘要不泄露隐藏身份，SETTLE/GAME_OVER 行落全量；
 * 实时局面以 game_nms_room.state_json 快照为唯一事实来源，本表供回放与后台审计）。
 *
 * @author lxq
 */
@Data
@TableName("game_nms_move")
public class GameNmsMove
{
    @TableId(type = IdType.AUTO)
    private Long id;

    private Long roomId;

    /** 大轮次（动作发生时） */
    private Integer roundNo;

    /** 动作序号（房间内从 1 递增） */
    private Integer moveNo;

    /** 动作座位（系统动作 NULL） */
    private Integer seatNo;

    /** 动作用户 ID（系统/机器人动作为座位玩家或 NULL） */
    private Long userId;

    /** 动作（START/TURN/PLAY/RESPOND/DISCARD/VOTE/TRADE/SKILL/ROUND/DAMAGED/DIE/GAME_OVER） */
    private String action;

    /** 行为摘要 JSON */
    private String detailJson;

    /** 是否自动动作（1=超时系统代跑/机器人） */
    private Integer autoFlag;

    private LocalDateTime createTime;

    public static final String ACTION_TURN = "TURN";

    public static final String ACTION_PLAY = "PLAY";

    public static final String ACTION_END_PLAY = "END_PLAY";

    public static final String ACTION_DISCARD = "DISCARD";

    public static final String ACTION_TRADE = "TRADE";

    public static final String ACTION_DAMAGED = "DAMAGED";

    public static final String ACTION_DIE = "DIE";

    public static final String ACTION_ROUND = "ROUND";

    public static final String ACTION_GAME_OVER = "GAME_OVER";
}
