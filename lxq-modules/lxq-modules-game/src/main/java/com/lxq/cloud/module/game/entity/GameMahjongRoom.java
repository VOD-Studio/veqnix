package com.lxq.cloud.module.game.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 红中麻将房间（4 人；局面唯一事实来源=state_json 全量快照，current_seat=首个待动作座位，
 * deadline 驱动超时，state_version 乐观锁；rule_json 开局后不可改）。
 *
 * @author lxq
 */
@Data
@TableName("game_mahjong_room")
public class GameMahjongRoom
{
    @TableId(type = IdType.AUTO)
    private Long id;

    /** 房间号（M+时间戳+随机；用户展示与按号加入） */
    private String roomNo;

    /** 游戏类型编码（恒为 mahjong） */
    private String gameType;

    /** 房主用户 ID（固定 0 号座位=庄家先摸牌） */
    private Long ownerId;

    /** 谁能加入（PUBLIC/FRIEND/CODE） */
    private String accessMode;

    /** 多局标识（首局房间ID），单局为空 */
    private Long matchId;

    /** 约定总局数，单局为空 */
    private Integer matchRounds;

    /** 当前第几局，单局为空 */
    private Integer matchRound;

    /** 状态（WAITING/PLAYING/SETTLED/CANCELED/ABORTED/EXPIRED） */
    private String status;

    /** 规则配置 JSON（RuleConfig 全量） */
    private String ruleJson;

    /** 是否含东南西北发白字牌（0=112 张，1=136 张；列表筛选冗余列） */
    private Integer includeHonors;

    /** 摸牌次数（回合计数，审计分组） */
    private Integer turnNo;

    /** 当前阶段（DRAWN/CLAIM，终局置 NULL） */
    private String phase;

    /** 当前首个待动作座位（终局置 NULL） */
    private Integer currentSeat;

    /** 当前动作截止时间 */
    private LocalDateTime deadline;

    /** 状态版本（条件 UPDATE 乐观锁） */
    private Integer stateVersion;

    /** 全量状态快照 JSON（含隐藏手牌，严禁直出客户端） */
    private String stateJson;

    /** 结果（WIN 胡牌/DRAW 流局） */
    private String result;

    /** 胡牌座位（流局 NULL） */
    private Integer winnerSeat;

    /** 审计动作数（与 game_mahjong_move 行数一致） */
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

    public static final String RESULT_WIN = "WIN";

    public static final String RESULT_DRAW = "DRAW";

    public static final String TYPE_CODE = "mahjong";
}
