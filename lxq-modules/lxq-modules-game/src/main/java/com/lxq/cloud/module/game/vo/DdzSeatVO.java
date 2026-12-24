package com.lxq.cloud.module.game.vo;

import lombok.Data;

import java.io.Serializable;
import java.util.List;

/**
 * 斗地主座位视图（玩家信息 + 座位状态；快照/列表/结算/后台详情通用，
 * cardCount/hand/scoreDelta 按场景填充）。
 *
 * @author lxq
 */
@Data
public class DdzSeatVO implements Serializable
{
    private static final long serialVersionUID = 1L;

    private Long roomId;

    private Integer seatNo;

    private Long userId;

    private String userName;

    private String nickName;

    private String avatar;

    /** 角色（0未定 1地主 2农民） */
    private Integer role;

    /** 本局叫分（null=尚未叫；0=不叫） */
    private Integer bidScore;

    /** 当前手牌数（重放推导；结算后为 0） */
    private Integer cardCount;

    /** 是否胜方（结算后） */
    private Integer isWinner;

    /** 再来一局意愿（1=已确认） */
    private Integer rematch;

    /** 结算明细：得失展示（±倍数；地主 ±(N-1)×倍数、农民 ±倍数，仅展示无资产） */
    private Integer scoreDelta;

    /** 终局亮牌：剩余手牌（仅结算快照填充） */
    private List<Integer> hand;

    /** 是否房主 */
    private Boolean owner;
}
