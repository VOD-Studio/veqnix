package com.lxq.cloud.module.game.vo;

import lombok.Data;

import java.io.Serializable;

/**
 * 牛马杀座位视图（大厅/房间/后台通用；身份字段仅在对接收者可见时填充——脱敏由快照构建器负责）。
 *
 * @author lxq
 */
@Data
public class NmsSeatVO implements Serializable
{
    private static final long serialVersionUID = 1L;

    private Long roomId;

    private Integer seatNo;

    private Long userId;

    private String userName;

    private String nickName;

    private String avatar;

    /** 是否机器人 */
    private Boolean isBot;

    /** 机器人难度 */
    private String botLevel;

    /** 身份（null=对你不可见；老板/本人/出局者/终局可见） */
    private String role;

    /** 是否存活 */
    private Boolean alive;

    /** 体力（公开） */
    private Integer hp;

    /** 体力上限 */
    private Integer maxHp;

    /** 存款（仅本人视角填充；老板恒 0，公账单列） */
    private Integer money;

    /** 负债标记（公开） */
    private Boolean inDebt;

    /** 手牌数（公开） */
    private Integer handCount;

    /** 装备（公开）：weapon/armor/horseDef/horseAtk 的卡牌视图 */
    private NmsCardVO weapon;

    private NmsCardVO armor;

    private NmsCardVO horseDef;

    private NmsCardVO horseAtk;

    /** 判定区（公开，牌面公开） */
    private java.util.List<NmsCardVO> judgeArea;

    /** 常驻技能（仅本人视角填充） */
    private java.util.List<NmsSkillVO> skills;

    /** 是否房主 */
    private Boolean owner;

    /** 是否胜方（结算后） */
    private Integer isWinner;

    /** 再来一局意愿（1=已确认） */
    private Integer rematch;

    /** 死因（出局后公开） */
    private String deathReason;

    /** 本轮已投过票（绩效收集期展示） */
    private Boolean voted;
}
