package com.lxq.cloud.module.game.nms.engine;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.lxq.cloud.module.game.nms.card.NmsCard;
import com.lxq.cloud.module.game.nms.enums.NmsPhase;
import lombok.Data;

import java.security.SecureRandom;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 牛马杀游戏状态聚合根（引擎内存权威；每条动作路径结束后整体序列化进 game_nms_room.state_json）。
 *
 * <p>并发纪律：仅在房间条带锁内变更；SecureRandom 为瞬态字段（不序列化，恢复时重建）。
 *
 * @author lxq
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class NmsGameState
{
    /** 房间 ID */
    private long roomId;

    /** 人数模式（4~8） */
    private int playerMode;

    /** 房主座位 */
    private int ownerSeat;

    /** 机器人难度 */
    private String botLevel = "NORMAL";

    /** 玩家（下标=座位号） */
    private List<NmsPlayerState> players = new ArrayList<>();

    /** 大轮次（从 1 起；全员各行动一次为一圈） */
    private int round = 0;

    /** 当前回合座位指针 */
    private int turnSeat = -1;

    /** 本圈起点座位（整圈结算触发判定；成员死亡时自动后移） */
    private int roundStartSeat = 0;

    /** 当前阶段 */
    private NmsPhase phase;

    /** 老板座位（明牌） */
    private int bossSeat = -1;

    /** 公司公账（老板资金） */
    private int companyMoney;

    /** 摸牌堆（牌堆顶=末尾） */
    private List<NmsCard> drawPile = new ArrayList<>();

    /** 弃牌堆 */
    private List<NmsCard> discardPile = new ArrayList<>();

    /** 工作队列（任务自带上下午文，跨询问续跑） */
    private Deque<NmsInterop.NmsTask> queue = new ArrayDeque<>();

    /** 当前活跃询问（全桌唯一；null=无等待） */
    private NmsInterop.NmsAsk ask;

    /** 多人收集（绩效投票/常驻卡 2 选 1；与 ask 互斥） */
    private NmsInterop.NmsCollect collect;

    /** 公开日志（环形，封顶 200 条） */
    private List<NmsInterop.NmsLogEntry> logs = new ArrayList<>();

    /** 经济流水（环形，封顶 100 条；按接收者过滤出 VO） */
    private List<NmsInterop.NmsEcoLog> ecoLogs = new ArrayList<>();

    /** 桌面出牌记录（公开环形，封顶 40 条：谁打出/使用了哪些牌，前端中央出牌区展示） */
    private List<NmsInterop.NmsTablePlay> tablePlays = new ArrayList<>();

    /** 当前公司事件编码（展示） */
    private String companyEvent;

    /** 当前公司事件生效轮次 */
    private int companyEventRound;

    /** 年终评优标记（本圈绩效奖金翻倍） */
    private boolean voteBonus;

    /** 绩效投票已进行的轮次集合（3、6 各一次；防重复触发） */
    private Set<Integer> votedRounds = new HashSet<>();

    /** 本圈生活成本已结算标记 */
    private boolean lifeCostDone;

    /** 逐圈死亡顺位（结算展示） */
    private List<Integer> deathOrder = new ArrayList<>();

    /** 终局结果（BOSS_WIN/WORKER_WIN/SPY_WIN） */
    private String result;

    /** 胜方阵营（BOSS_SIDE/REBEL_SIDE/SPY_SIDE） */
    private String winnerCamp;

    /** 胜方座位集合 */
    private Set<Integer> winnerSeats = new HashSet<>();

    /** 终局原因描述 */
    private String endReason;

    /** 是否终局（服务层据此固化结算） */
    private boolean finished;

    /** 状态版本（服务层条件 UPDATE 乐观锁） */
    private int version;

    /** 审计动作数（服务层 move 表同步） */
    private int moveCount;

    /** 瞬态：服务端权威随机源（不序列化，恢复后懒重建） */
    private transient SecureRandom random;

    @com.fasterxml.jackson.annotation.JsonIgnore
    public SecureRandom getRandom()
    {
        if (random == null)
        {
            random = new SecureRandom();
        }
        return random;
    }
}
