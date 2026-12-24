package com.lxq.cloud.module.ai.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lxq.cloud.module.ai.base.AiBaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.util.Date;

/**
 * AI 用户统计对象 ai_user_stat
 *
 * @author lxq
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("ai_user_stat")
public class AiUserStat extends AiBaseEntity
{
    private static final long serialVersionUID = 1L;

    /** 用户ID */
    private Long userId;

    /** 累计消耗 token */
    private Long totalTokens;

    /** 累计调用次数 */
    private Long callCount;

    /** 最近活跃时间 */
    private Date lastActiveTime;
}
