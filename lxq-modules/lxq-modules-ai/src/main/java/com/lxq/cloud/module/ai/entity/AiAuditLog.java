package com.lxq.cloud.module.ai.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lxq.cloud.module.ai.base.AiBaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** AI 修改、确认、取消和超时事件的不可变审计摘要。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("ai_audit_log")
public class AiAuditLog extends AiBaseEntity
{
    private static final long serialVersionUID = 1L;

    private Long actionId;
    private Long actorUserId;
    private Long targetUserId;
    private String domainType;
    private String operationType;
    private String beforeJson;
    private String afterJson;
    private String confirmationMethod;
    private String resultStatus;
    private String resultMessage;
    private String clientIp;
}
