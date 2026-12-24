package com.lxq.cloud.module.ai.dto;

import lombok.Data;
import io.swagger.v3.oas.annotations.media.Schema;

/** Agent 操作二次确认请求。 */
@Data
@Schema(description = "AI Agent 操作确认请求")
public class AgentConfirmationRequest
{
    /** 必须为“确认执行”或前端固定值 CONFIRM。 */
    @Schema(description = "固定为 CONFIRM 或 确认执行", requiredMode = Schema.RequiredMode.REQUIRED)
    private String confirmation;
    /** 管理员修改他人数据时必填。 */
    @Schema(description = "管理员跨用户操作时必填", format = "password", accessMode = Schema.AccessMode.WRITE_ONLY)
    private String adminPassword;
    /** 预留 TOTP；当前部署使用管理员二次密码。 */
    @Schema(description = "预留 TOTP 字段", accessMode = Schema.AccessMode.WRITE_ONLY)
    private String totp;
}
