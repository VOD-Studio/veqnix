package com.lxq.cloud.module.game.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 斗地主座位实体（房间成员；(room_id,user_id) 与 (room_id,seat_no) 双唯一防重复入座/占座）。
 *
 * @author lxq
 */
@Data
@TableName("game_ddz_seat")
public class GameDdzSeat implements Serializable
{
    private static final long serialVersionUID = 1L;

    /** 角色未定（叫分期） */
    public static final int ROLE_UNSET = 0;

    /** 地主 */
    public static final int ROLE_LANDLORD = 1;

    /** 农民 */
    public static final int ROLE_FARMER = 2;

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long roomId;

    /** 座位号（0=房主；出牌顺序 0→1→2→3 循环） */
    private Integer seatNo;

    private Long userId;

    /** 本局角色（0未定 1地主 2农民；重新发牌时重置） */
    private Integer role;

    /** 本人本局叫分（0=不叫；展示用） */
    private Integer bidScore;

    /** 是否胜方（结算写入） */
    private Integer isWinner;

    /** 本局得分（正赢负输，结算写入） */
    private Integer score;

    /** 再来一局意愿（全员确认后自动建新房同座次） */
    private Integer rematch;

    private LocalDateTime createTime;
}
