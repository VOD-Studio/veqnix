package com.lxq.cloud.module.game.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 狼人杀房间（6~12 人；局面唯一事实来源=state_json 全量快照含全部身份，current_seat=首个
 * 待动作座位，deadline 驱动超时，state_version 乐观锁；rule_json 开局后不可改）。
 *
 * @author lxq
 */
@Data
@TableName("game_werewolf_room")
public class GameWerewolfRoom
{
    @TableId(type = IdType.AUTO)
    private Long id;

    /** 房间号（W+时间戳+随机；用户展示与按号加入） */
    private String roomNo;

    /** 游戏类型编码（恒为 werewolf） */
    private String gameType;

    /** 房主用户 ID（0 号座位） */
    private Long ownerId;

    /** 谁能加入（PUBLIC/FRIEND/CODE） */
    private String accessMode;

    /** 状态（WAITING/PLAYING/SETTLED/CANCELED/ABORTED/EXPIRED） */
    private String status;

    /** 板子配置 JSON（RuleConfig 全量） */
    private String ruleJson;

    /** 板子人数（列表冗余列） */
    private Integer playerCount;

    /** 天数（审计分组） */
    private Integer dayNo;

    /** 当前阶段（GUARD/WOLF/SEER/WITCH/SPEECH/VOTE/SHOT,终局置 NULL） */
    private String phase;

    /** 当前首个待动作座位（终局置 NULL） */
    private Integer currentSeat;

    /** 当前动作截止时间 */
    private LocalDateTime deadline;

    /** 状态版本（条件 UPDATE 乐观锁） */
    private Integer stateVersion;

    /** 全量状态快照 JSON（含全部身份,严禁直出客户端） */
    private String stateJson;

    /** 结果（GOOD_WIN/WOLF_WIN） */
    private String result;

    /** 审计动作数（与 game_werewolf_move 行数一致） */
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

    public static final String RESULT_GOOD_WIN = "GOOD_WIN";

    public static final String RESULT_WOLF_WIN = "WOLF_WIN";

    public static final String TYPE_CODE = "werewolf";
}
