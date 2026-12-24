package com.lxq.cloud.module.game.vo;

import lombok.Data;

import java.io.Serializable;
import java.util.List;

/**
 * 斗地主房间全量快照（ddz.state 帧与 REST 详情共用；每次动作后按接收者过滤手牌推全员）。
 *
 * <p>前端不做规则引擎：myTurn/canPlay/mustLead 由服务端判定；
 * "要不起"时 canPlay=false 前端自动勾选"不出"；倒计时用 deadline（epoch 毫秒）渲染。
 *
 * @author lxq
 */
@Data
public class DdzStateVO implements Serializable
{
    private static final long serialVersionUID = 1L;

    private Long roomId;

    private String roomNo;

    private String gameType;

    /** 人数模式（3/4） */
    private Integer playerMode;

    private String status;

    /** 发牌轮次 */
    private Integer roundNo;

    private Long ownerId;

    /** 我的座位（-1=非成员/观战视角） */
    private Integer mySeat;

    /** 座位列表（含玩家信息；cardCount 按重放推导） */
    private List<DdzSeatVO> seats;

    /** 地主座位（叫分结束前 null） */
    private Integer landlordSeat;

    /** 地主叫分 */
    private Integer bidScore;

    /** 当前实时倍数（叫分×2^已出炸弹数；结算后为最终倍数） */
    private Integer multiplier;

    /** 当前动作座位 */
    private Integer currentSeat;

    /** 当前动作截止（epoch 毫秒；null=无倒计时） */
    private Long deadline;

    /** 我的手牌（rank 升序；非成员为空） */
    private List<Integer> myHand;

    /** 轮到我动作 */
    private Boolean myTurn;

    /** 我还有牌可出（false=只能过牌；仅我回合时有意义） */
    private Boolean canPlay;

    /** 我必须先出（新一轮首出，不能过牌） */
    private Boolean mustLead;

    /** 底牌（地主确定后对全员亮明；此前 null） */
    private List<Integer> bottomCards;

    /** 本轮叫分记录（seatNo/score/auto，按时间序） */
    private List<BidItem> bids;

    /** 各座位最近一次出牌动作（当前显示在桌面上；新一轮后保留直至其再次动作） */
    private List<SeatAction> lastActions;

    /** 结算明细（仅 SETTLED） */
    private DdzOverVO over;

    /** 服务端时间戳（epoch 毫秒，倒计时校准） */
    private Long serverTime;

    /** 多局进度和累计得分，单局为空 */
    private GameMatchVO match;

    /**
     * 叫分记录项。
     */
    public record BidItem(int seatNo, int score, boolean auto)
    {
    }

    /**
     * 座位桌面动作（pass=true 显示"不出"，否则显示 cards）。
     */
    public record SeatAction(int seatNo, boolean pass, List<Integer> cards, String comboType)
    {
    }
}
