package com.lxq.cloud.module.ai.dto;

import lombok.Data;

import java.util.Date;
import java.util.List;

/** 前端确认卡片模型。 */
@Data
public class AgentActionView
{
    private String actionToken;
    /** 已绑定到生成任务时，对应的助手消息 ID。 */
    private Long messageId;
    private Long sessionId;
    private Long targetUserId;
    private String domain;
    private String title;
    private String status;
    private boolean adminVerificationRequired;
    private Date expiresAt;
    private List<ChangeItem> changes;
    /** 以下字段供历史会话回放：创建时间用于与消息对位，执行时间/失败原因用于终态展示 */
    private Date createdAt;
    private Date executedAt;
    private String errorMessage;

    @Data
    public static class ChangeItem
    {
        private String field;
        private String label;
        private Object oldValue;
        private Object newValue;
    }
}
