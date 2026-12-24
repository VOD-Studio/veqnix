package com.lxq.cloud.module.ai.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@Data
@TableName("ai_generation_job")
public class AiGenerationJob
{
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    private Long sessionId;
    private Long userMessageId;
    private Long messageId;
    private String clientRequestId;
    private String requestHash;
    private String username;
    private String datasource;
    private String status;
    private long version;
    private int attempt;
    private String actionToken;
    private String errorMessage;
}
