package com.lxq.cloud.module.ai.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lxq.cloud.module.ai.base.AiBaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.util.Date;

/** 两阶段 AI Agent 待确认操作。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("ai_agent_action")
public class AiAgentAction extends AiBaseEntity
{
    private static final long serialVersionUID = 1L;

    private String actionToken;
    private Long sessionId;
    private Long actorUserId;
    private Long targetUserId;
    private String domainType;
    private Long resourceId;
    private String actionStatus;
    private String changesJson;
    private String beforeJson;
    private String afterJson;
    private Boolean adminVerificationRequired;
    private String confirmationMethod;
    private Date expiresAt;
    private Date confirmedAt;
    private Date executedAt;
    private String errorMessage;
}
