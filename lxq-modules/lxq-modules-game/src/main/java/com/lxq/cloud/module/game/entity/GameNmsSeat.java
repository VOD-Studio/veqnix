package com.lxq.cloud.module.game.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 牛马杀座位（房间成员/机器人标记/身份与结算冗余列；快照为实时事实来源，
 * 本表 role/alive/hp/money/is_winner 在开局与结算时固化供历史与后台查询）。
 *
 * @author lxq
 */
@Data
@TableName("game_nms_seat")
public class GameNmsSeat
{
    @TableId(type = IdType.AUTO)
    private Long id;

    private Long roomId;

    /** 座位号（0=房主；行动顺位 0→1→…→N-1 循环） */
    private Integer seatNo;

    /** 入座用户 ID（机器人为负数虚拟 ID） */
    private Long userId;

    /** 是否机器人 */
    private Integer isBot;

    /** 机器人难度（覆盖房间默认） */
    private String botLevel;

    /** 身份（BOSS/LOYAL_STAFF/SLAVE_WORKER/SPY；开局写入） */
    private String role;

    /** 是否存活（结算固化） */
    private Integer alive;

    /** 终局体力（结算固化） */
    private Integer hp;

    /** 终局存款/公账（结算固化） */
    private Integer money;

    /** 是否胜方（结算写入） */
    private Integer isWinner;

    /** 再来一局意愿 */
    private Integer rematch;

    private LocalDateTime createTime;

    public static final int WINNER_NO = 0;

    public static final int WINNER_YES = 1;
}
