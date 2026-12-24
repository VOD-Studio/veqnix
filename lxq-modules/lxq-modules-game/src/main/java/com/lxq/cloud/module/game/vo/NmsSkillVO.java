package com.lxq.cloud.module.game.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * 牛马杀常驻技能视图（本人可见；候选/已持有通用）。
 *
 * @author lxq
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class NmsSkillVO implements Serializable
{
    private static final long serialVersionUID = 1L;

    private String code;

    private String name;

    /** normal/advanced */
    private String level;

    /** 是否锁定技 */
    private Boolean passive;

    /** 剩余次数描述（锁定=被动；-1=每轮1次；>0=每局 N 次） */
    private String budgetLabel;

    private String description;
}
