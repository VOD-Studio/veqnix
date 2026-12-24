package com.lxq.cloud.module.game.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 牛马杀房间（4~8 人身份推理卡牌；局面唯一事实来源=state_json 全量快照，
 * current_seat=当前待动作/应答座位，deadline 驱动超时，state_version 乐观锁）。
 *
 * @author lxq
 */
@Data
@TableName("game_nms_room")
public class GameNmsRoom
{
    @TableId(type = IdType.AUTO)
    private Long id;

    /** 房间号（N+时间戳+随机） */
    private String roomNo;

    /** 游戏类型编码（恒为 nms） */
    private String gameType;

    /** 人数模式（4~8） */
    private Integer playerMode;

    /** 机器人难度（SIMPLE/NORMAL/HARD） */
    private String botLevel;

    /** 房主用户 ID（固定 0 号座位） */
    private Long ownerId;

    /** 谁能加入（PUBLIC/FRIEND/CODE） */
    private String accessMode;

    /** 状态（WAITING/DEALING/PLAYING/SETTLED/CANCELED/ABORTED/EXPIRED） */
    private String status;

    /** 当前大轮次 */
    private Integer roundNo;

    /** 当前阶段（PREPARE/JUDGE/DRAW/PLAY/DISCARD/END/PICK/VOTE/SETTLE） */
    private String phase;

    /** 当前待动作座位 */
    private Integer currentSeat;

    /** 当前动作截止时间 */
    private LocalDateTime deadline;

    /** 状态版本（条件 UPDATE 乐观锁） */
    private Integer stateVersion;

    /** 全量状态快照 JSON（含隐藏信息，严禁直出客户端） */
    private String stateJson;

    /** 结果（BOSS_WIN/WORKER_WIN/SPY_WIN） */
    private String result;

    /** 胜方阵营（BOSS_SIDE/REBEL_SIDE/SPY_SIDE） */
    private String winnerCamp;

    /** 审计动作数（与 game_nms_move 行数一致） */
    private Integer moveCount;

    private LocalDateTime startTime;

    private LocalDateTime endTime;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;

    public static final String STATUS_WAITING = "WAITING";

    public static final String STATUS_PLAYING = "PLAYING";

    public static final String STATUS_SETTLED = "SETTLED";

    public static final String STATUS_CANCELED = "CANCELED";

    public static final String STATUS_ABORTED = "ABORTED";

    public static final String STATUS_EXPIRED = "EXPIRED";

    public static final String TYPE_CODE = "nms";
}
