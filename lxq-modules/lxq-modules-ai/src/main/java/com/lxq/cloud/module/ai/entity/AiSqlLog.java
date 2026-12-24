package com.lxq.cloud.module.ai.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lxq.cloud.module.ai.base.AiBaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * NL2SQL 执行审计日志 ai_sql_log
 *
 * @author lxq
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("ai_sql_log")
public class AiSqlLog extends AiBaseEntity
{
    private static final long serialVersionUID = 1L;

    /** 执行用户ID */
    private Long userId;

    /** 会话ID */
    private Long sessionId;

    /** 目标业务库（NL2SQL 路由键） */
    private String targetDb;

    /** 执行的 SQL（仅 SELECT） */
    private String sqlText;

    /** 结果摘要（前几行预览） */
    private String resultSummary;

    /** 返回行数 */
    private Integer rowCount;

    /** 执行耗时（毫秒） */
    private Long execTime;

    /** 失败原因 */
    private String errorMsg;
}
