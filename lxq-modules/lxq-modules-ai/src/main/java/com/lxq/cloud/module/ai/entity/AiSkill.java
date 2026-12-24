package com.lxq.cloud.module.ai.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lxq.cloud.module.ai.base.AiBaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * AI 技能对象 ai_skill
 *
 * @author lxq
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("ai_skill")
public class AiSkill extends AiBaseEntity
{
    private static final long serialVersionUID = 1L;

    /** 技能名称 */
    private String name;

    /** 类型（USER用户级 GLOBAL全局级） */
    private String type;

    /** 归属用户ID（全局技能为空） */
    private Long userId;

    /** 触发条件JSON */
    private String triggerConditions;

    /** 推荐动作JSON */
    private String actions;

    /** 命中次数 */
    private Long hitCount;

    /** 备注 */
    private String remark;
}
