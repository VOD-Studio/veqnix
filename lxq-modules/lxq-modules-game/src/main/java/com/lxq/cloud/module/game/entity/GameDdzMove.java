package com.lxq.cloud.module.game.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 斗地主动作日志实体（局面唯一事实来源：DEAL/BID/PLAY/PASS/SETTLE 按序追加，
 * 当前局面由重放推导——手牌不落 room/seat 表；(room_id,move_no) 唯一键兜底幂等）。
 *
 * @author lxq
 */
@Data
@TableName("game_ddz_move")
public class GameDdzMove implements Serializable
{
    private static final long serialVersionUID = 1L;

    public static final String ACTION_DEAL = "DEAL";

    public static final String ACTION_BID = "BID";

    public static final String ACTION_PLAY = "PLAY";

    public static final String ACTION_PASS = "PASS";

    public static final String ACTION_SETTLE = "SETTLE";

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long roomId;

    /** 发牌轮次（对应当前局；重发后新 DEAL 行递增） */
    private Integer roundNo;

    /** 动作序号（房间内从 1 递增） */
    private Integer moveNo;

    /** 动作座位（DEAL/SETTLE 系统动作为 null） */
    private Integer seatNo;

    /** 动作用户ID（DEAL/SETTLE 为 null） */
    private Long userId;

    /** 动作（DEAL/BID/PLAY/PASS/SETTLE） */
    private String action;

    /** BID：叫分（0=不叫） */
    private Integer bidScore;

    /** 牌数据 JSON（DEAL={"hands":{"座位":[牌]},"bottom":[底牌]}；PLAY=[牌ID数组]；SETTLE=结算摘要） */
    private String cardsJson;

    /** PLAY：服务端判定牌型（审计/回放展示） */
    private String comboType;

    /** PLAY：牌型主 rank 快照 */
    private Integer comboRank;

    /** PLAY：本手后的实时倍数（炸弹/王炸翻倍快照） */
    private Integer multiplierAfter;

    /** 是否超时自动动作（1=超时系统代跑） */
    private Integer autoFlag;

    private LocalDateTime createTime;
}
