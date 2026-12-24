package com.lxq.cloud.module.game.vo;

import com.lxq.cloud.module.game.mahjong.engine.MahjongRuleConfig;
import lombok.Data;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/**
 * 麻将按人脱敏快照（主推送帧 mahjong.state / REST 详情同构）。
 * 手牌只发本人；他人仅张数；听牌提示仅本人；公开日志不含摸牌内容。
 *
 * @author lxq
 */
@Data
public class MahjongStateVO implements Serializable
{
    private static final long serialVersionUID = 1L;

    private Long roomId;

    private String roomNo;

    private String gameType;

    /** WAITING/PLAYING/SETTLED/CANCELED/ABORTED/EXPIRED */
    private String status;

    /** 房间规则（开局后不变，如实展示） */
    private MahjongRuleConfig rule;

    private Integer wallCount;

    private Integer poolSize;

    private Integer turnSeat;

    private Integer turnNo;

    /** DRAWN/CLAIM/FINISHED；等待/终局 null */
    private String phase;

    /** 当前待动作座位（DRAWN=回合座位；CLAIM 期只对本人透出自己是否待表态，他人不知谁可碰杠） */
    private Integer currentSeat;

    /** 截止时间（epoch 毫秒） */
    private Long deadline;

    /** 服务器时间（前端时钟校准） */
    private Long serverTime;

    private Integer version;

    private Integer mySeat;

    private Boolean myTurn;

    /** 我的手牌（仅本人；非成员/他人为 null） */
    private List<String> myHand;

    private MahjongOptionsVO myOptions;

    private List<MahjongMeldVO> myMelds = new ArrayList<>();

    private List<MahjongDiscardVO> myDiscards = new ArrayList<>();

    private Integer lastDiscardSeat;

    private MahjongDiscardVO lastDiscard;

    /** 碰杠窗口是否开启（他人只知有人在考虑，不知是谁） */
    private Boolean claimOpen;

    /** 碰杠窗口中我的待表态座位（仅当我在待表态名单里：[mySeat]；否则空） */
    private List<Integer> claimPending;

    private List<MahjongSeatVO> seats = new ArrayList<>();

    /** 公开日志（最近 80 条） */
    private List<MahjongLogVO> logs = new ArrayList<>();

    /** 结算明细（终局填充） */
    private MahjongOverVO over;

    private Long ownerId;

    /** 多局进度和累计得分，单局为空 */
    private GameMatchVO match;
}
