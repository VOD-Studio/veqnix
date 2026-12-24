package com.lxq.cloud.module.game.mahjong.engine;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.lxq.cloud.module.game.mahjong.enums.MahjongPhase;
import lombok.Data;

import java.io.Serializable;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * 麻将对局状态聚合根（引擎内存权威；每条动作路径结束后整体序列化进 game_mahjong_room.state_json）。
 *
 * <p>牌墙方向：wall[0] 是下一次正常摸牌，wall 末尾是杠后补牌端；两者相向消耗，wall 为空即无法摸牌。
 *
 * <p>并发纪律：仅在房间条带锁内变更；Random 为瞬态字段（不序列化，恢复时重建）。
 *
 * @author lxq
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class MahjongGameState implements Serializable
{
    private static final long serialVersionUID = 1L;

    private long roomId;

    private MahjongRuleConfig rule = MahjongRuleConfig.defaults();

    /** 座位（下标=座位号，固定 4） */
    private List<MahjongPlayerState> players = new ArrayList<>();

    /** 牌墙（见类注释方向约定） */
    private List<String> wall = new ArrayList<>();

    /** 当前回合座位 */
    private int turnSeat = -1;

    /** 摸牌次数（回合计数，审计分组用） */
    private int turnNo;

    private MahjongPhase phase;

    /** 本回合摸到的牌（碰后待出=null；胡牌必须有摸牌） */
    private String drawnTile;

    /** 本回合摸牌是否来自杠后补牌（再胡=杠上开花） */
    private boolean afterKong;

    private Integer lastDiscardSeat;

    private MahjongDiscard lastDiscard;

    private MahjongClaim claim;

    /** 公开日志（环形，封顶 200 条） */
    private List<MahjongLog> logs = new ArrayList<>();

    private int logSeq;

    private MahjongSettlement settlement;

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

    public MahjongPlayerState player(int seat)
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

    /** 规则中的赖子牌（zhongAsWild=false 时无赖子） */
    public String wildTile()
    {
        return rule != null && rule.isZhongAsWild() ? MahjongTiles.ZHONG : null;
    }
}
