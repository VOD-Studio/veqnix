package com.lxq.cloud.module.game.vo;

import lombok.Data;

import java.io.Serializable;
import java.util.List;
import java.util.Map;

/**
 * 牛马杀待办提示（仅发给被询问者本人；前端据此渲染按钮与选择面板）。
 *
 * @author lxq
 */
@Data
public class NmsPromptVO implements Serializable
{
    private static final long serialVersionUID = 1L;

    /** 询问类型（NmsAskKind） */
    private String kind;

    /** 截止时间（epoch 毫秒） */
    private Long deadline;

    /** 提示语（服务端生成，前端直接展示） */
    private String message;

    /** DODGE/RESCUE/SHIELD/RETALIATE/COUNTER/PIERCE：可打出的手牌 uid */
    private List<Long> playableCards;

    /** DISCARD：需弃张数 */
    private Integer need;

    /** VOTE：可投目标座位 */
    private List<Integer> candidates;

    /** SKILL_PICK：候选技能（code/name/description 已展开） */
    private List<NmsSkillVO> offers;

    /** BOSS_TIE：阶段（high/low）与平票座位 */
    private String stage;

    private List<Integer> tied;

    /** BOSS_FINE：罚款金额 */
    private Integer fine;

    /** TRADE_ANSWER：发起人/金额/牌 */
    private Long fromSeat;

    private Integer money;

    private List<NmsCardVO> tradeCards;

    /** BORROW_ANSWER：借款人/金额 */
    private Integer debtorSeat;

    private Integer borrowAmount;

    /** BORROW_BLADE：指向对象 */
    private Integer victimSeat;

    /** ALIGN_PICK：对手已亮出的点数（展示） */
    private Integer rivalRank;

    /** OKR_CHAIN：建议目标 */
    private Integer suggestTarget;

    /** 多余上下文（各询问私有小字段，前端按需读取） */
    private Map<String, Object> extra;
}
