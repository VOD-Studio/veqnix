package com.lxq.cloud.module.ai.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lxq.cloud.module.ai.base.AiBaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * AI MCP 工具配置对象 ai_mcp_tool
 *
 * @author lxq
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("ai_mcp_tool")
public class AiMcpTool extends AiBaseEntity
{
    private static final long serialVersionUID = 1L;

    /** 工具名称 */
    private String toolName;

    /** 所属 MCP Server 名称 */
    private String serverName;

    /** 工具描述 */
    private String description;

    /** MCP 服务端点 */
    private String endpoint;

    /** 鉴权配置JSON */
    private String authConfig;

    /** 备注 */
    private String remark;
}
