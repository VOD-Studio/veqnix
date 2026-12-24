package com.lxq.cloud.module.game.werewolf.engine;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.lxq.cloud.module.game.werewolf.enums.WerewolfPhase;
import com.lxq.cloud.module.game.werewolf.enums.WerewolfRole;
import lombok.Data;

import java.io.Serializable;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * 狼人对局状态聚合根（引擎内存权威；每条动作路径结束后整体序列化进 game_werewolf_room.state_json）。
 *
 * <p>并发纪律：仅在房间条带锁内变更；Random 为瞬态字段（不序列化，恢复时重建）。
 *
 * <p>脱敏红线：players[].role 是最高机密——他人角色只在终局公开；狼人同伴互见、预言家查验
 * 记录、女巫药水状态、守卫连守约束均由 ViewBuilder 按查看者定向放开，本类不感知视图。
 *
 * @author lxq
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class WerewolfGameState implements Serializable
{
    private static final long serialVersionUID = 1L;

    private long roomId;

    private WerewolfRuleConfig rule = WerewolfRuleConfig.defaults();

    /** 座位（下标=座位号，6~12 人） */
    private List<WerewolfPlayerState> players = new ArrayList<>();

    /** 天数（开局第一夜=1；天亮结算→白天→投票→入夜时 +1） */
    private int dayNo = 1;

    private WerewolfPhase phase;

    /** 当前待动作座位（夜晚=行动者；发言=当前发言者；投票/狼步=null 表示多人同时可动） */
    private Integer currentSeat;

    /** 发言起始座位（按"死者下一位"轮换；平安夜轮换推进，保证每轮起点公平） */
    private int speechStartSeat;

    /** 当前白天的发言顺序（进入 SPEECH 时按存活座位从 speechStartSeat 起排定） */
    private List<Integer> speechOrder = new ArrayList<>();

    /** 今日已完成发言的座位 */
    private List<Integer> spokenSeats = new ArrayList<>();

    /** 本轮投票：投票人座位 → 目标座位（-1=弃票；LinkedHashMap 保持先后） */
    private Map<Integer, Integer> votes = new LinkedHashMap<>();

    /** 今夜狼人锁定的击杀目标（null=尚未锁定/空刀待定） */
    private Integer wolfTarget;

    /** 今夜守卫守护目标（-1=空守；未到守卫步=-2 哨兵） */
    private int guardTarget = -2;

    /** 今夜预言家查验目标（null=未验/跳过） */
    private Integer seerTarget;

    /** 预言家累计查验记录：座位 → 是否狼人（仅预言家本人可见） */
    private Map<Integer, Boolean> seerChecks = new LinkedHashMap<>();

    /** 今夜原始被杀者（女巫知情用；空刀=null；守卫/解药结算在 DAWN 进行） */
    private Integer nightVictim;

    /** 今夜女巫是否已用解药 */
    private boolean witchSavedTonight;

    /** 今夜女巫毒杀目标（结算用；null=未用） */
    private Integer witchPoisonTarget;

    /** 天亮死亡名单（座位升序；公告与审计用） */
    private List<Integer> dawnDeaths = new ArrayList<>();

    /** 待开枪猎人座位（SHOT 阶段唯一行动者；null=无枪可开） */
    private Integer pendingShotSeat;
    /** 枪响来源（true=天亮被刀触发,结算后回白天发言;false=被放逐触发,结算后入夜） */
    private boolean shotAfterDawn;

    /** 公开日志（环形，封顶 300 条；只含白天公告与公开发言） */
    private List<WerewolfLog> logs = new ArrayList<>();
    /** 狼频道私聊（环形，封顶 50 条；仅狼人经 ViewBuilder 可见，不入公开日志与审计外泄） */
    @JsonIgnore
    private List<WerewolfLog> wolfChats = new ArrayList<>();

    private int logSeq;

    /** 终局结算（胜方/原因/全员亮牌） */
    private WerewolfSettlement settlement;

    /** 是否终局（服务层据此固化结算） */
    private boolean finished;

    /** 当前待动作截止时间（epoch 毫秒；终局 0） */
    private long deadline;

    /** 状态版本（服务层条件 UPDATE 乐观锁） */
    private int version;

    /** 瞬态：服务端权威随机源（不序列化，恢复后懒重建） */
    private transient Random random;

    @JsonIgnore
    public Random getRandom()
    {
        if (random == null)
        {
            random = new SecureRandom();
        }
        return random;
    }

    public WerewolfPlayerState player(int seat)
    {
        return players.get(seat);
    }

    public int playerCount()
    {
        return players.size();
    }

    public boolean isFinished()
    {
        return finished;
    }

    /** 存活座位列表（升序） */
    @JsonIgnore
    public List<Integer> getAliveSeats()
    {
        List<Integer> seats = new ArrayList<>();
        for (WerewolfPlayerState player : players)
        {
            if (player.isAlive())
            {
                seats.add(player.getSeatNo());
            }
        }
        return seats;
    }

    @JsonIgnore
    public List<WerewolfPlayerState> getAlivePlayers()
    {
        List<WerewolfPlayerState> result = new ArrayList<>();
        for (WerewolfPlayerState player : players)
        {
            if (player.isAlive())
            {
                result.add(player);
            }
        }
        return result;
    }

    /** 存活狼人座位（升序） */
    @JsonIgnore
    public List<Integer> getAliveWolfSeats()
    {
        List<Integer> seats = new ArrayList<>();
        for (WerewolfPlayerState player : players)
        {
            if (player.isAlive() && player.isWolf())
            {
                seats.add(player.getSeatNo());
            }
        }
        return seats;
    }

    /** 按角色找存活座位（找不到返回 null；板子缺该角色时同样 null） */
    public Integer getAliveSeatOfRole(WerewolfRole role)
    {
        for (WerewolfPlayerState player : players)
        {
            if (player.isAlive() && player.getRole() == role)
            {
                return player.getSeatNo();
            }
        }
        return null;
    }
}
