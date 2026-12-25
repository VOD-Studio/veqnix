package com.lxq.cloud.module.game.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 斗地主房间实体（27 号脚本；多人牌局，独立于双人 game_room）。
 *
 * <p>对局的唯一事实来源是 game_ddz_move 追加日志：当前手牌/轮次/倍数由重放推导，
 * 本行只存权威状态机（status/current_seat/deadline）与终局固化字段（result/multiplier）。
 * 动作推进走条件 UPDATE（WHERE status=? AND current_seat=? AND move_count=?），
 * 与服务端条带锁构成并发双保险（超时定时器与用户动作竞争同一把锁+同一条件）。
 *
 * @author lxq
 */
@Data
@TableName("game_ddz_room")
public class GameDdzRoom implements Serializable
{
    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 房间号（D+日期+随机，对用户展示与后台检索用） */
    private String roomNo;

    /** 游戏类型编码（冗余，恒为 ddz） */
    private String gameType;

    /** 人数模式（3=三人一副牌 4=四人两副牌） */
    private Integer playerMode;

    /** 房主用户ID（固定 0 号座位） */
    private Long ownerId;

    /** 谁能加入（PUBLIC/FRIEND/CODE） */
    private String accessMode;

    /** 多局标识（首局房间ID），单局为空 */
    private Long matchId;

    /** 约定总局数，单局为空 */
    private Integer matchRounds;

    /** 当前第几局，单局为空 */
    private Integer matchRound;

    /** 状态（WAITING/BIDDING/PLAYING/SETTLED/CANCELED/ABORTED/EXPIRED） */
    private String status;

    /** 地主座位号（叫分结束时写入；BIDDING 期为 null） */
    private Integer landlordSeat;

    /** 地主叫分（1/2/3，倍数基数） */
    private Integer bidScore;

    /** 最终倍数（结算固化=叫分×2^炸弹数×春天2） */
    private Integer multiplier;

    /** 春天标记（1=春天或反春天） */
    private Integer springFlag;

    /** 结果（LANDLORD_WIN/FARMER_WIN） */
    private String result;

    /** 发牌轮次（全不叫重新发牌 +1） */
    private Integer roundNo;

    /** 当前动作座位（BIDDING=叫分者 PLAYING=出牌者；终局置 null） */
    private Integer currentSeat;

    /** 当前动作截止时间（超时自动不叫/过牌/出最小单张） */
    private LocalDateTime deadline;

    /** 动作数（与 game_ddz_move 行数一致；条件 UPDATE 乐观锁字段） */
    private Integer moveCount;

    private LocalDateTime startTime;

    private LocalDateTime endTime;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
