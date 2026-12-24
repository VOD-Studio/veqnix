package com.lxq.cloud.module.ai.controller;

import com.lxq.cloud.module.ai.entity.AiMcpTool;
import com.lxq.cloud.module.ai.service.AiMcpToolService;
import com.lxq.common.core.domain.R;
import com.lxq.common.core.web.controller.BaseController;
import com.lxq.common.core.web.page.TableDataInfo;
import com.lxq.common.log.annotation.Log;
import com.lxq.common.log.enums.BusinessType;
import com.lxq.common.security.annotation.RequiresPermissions;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * AI MCP 工具管理
 *
 * @author lxq
 */
@RestController
@RequestMapping("/mcp")
public class AiMcpToolController extends BaseController
{
    private final AiMcpToolService mcpToolService;

    public AiMcpToolController(AiMcpToolService mcpToolService)
    {
        this.mcpToolService = mcpToolService;
    }

    @RequiresPermissions("ai:mcp:list")
    @GetMapping("/list")
    public TableDataInfo list(@RequestParam(value = "pageNum", defaultValue = "1") int pageNum,
                              @RequestParam(value = "pageSize", defaultValue = "20") int pageSize)
    {
        TableDataInfo table = new TableDataInfo();
        table.setRows(mcpToolService.page(pageNum, pageSize).getRecords());
        table.setTotal(mcpToolService.page(pageNum, pageSize).getTotal());
        return table;
    }

    @RequiresPermissions("ai:mcp:list")
    @GetMapping("/{id}")
    public R get(@PathVariable("id") Long id)
    {
        return R.ok(mcpToolService.getById(id));
    }

    @RequiresPermissions("ai:mcp:add")
    @Log(title = "AI-MCP工具", businessType = BusinessType.INSERT)
    @PostMapping
    public R add(@RequestBody AiMcpTool entity)
    {
        mcpToolService.add(entity);
        return R.ok();
    }

    @RequiresPermissions("ai:mcp:edit")
    @Log(title = "AI-MCP工具", businessType = BusinessType.UPDATE)
    @PutMapping
    public R edit(@RequestBody AiMcpTool entity)
    {
        mcpToolService.update(entity);
        return R.ok();
    }

    @RequiresPermissions("ai:mcp:status")
    @Log(title = "AI-MCP工具", businessType = BusinessType.UPDATE)
    @PutMapping("/status/{id}/{status}")
    public R status(@PathVariable("id") Long id, @PathVariable("status") String status)
    {
        mcpToolService.updateStatus(id, status);
        return R.ok();
    }

    @RequiresPermissions("ai:mcp:remove")
    @Log(title = "AI-MCP工具", businessType = BusinessType.DELETE)
    @DeleteMapping("/{id}")
    public R remove(@PathVariable("id") Long id)
    {
        mcpToolService.delete(id);
        return R.ok();
    }
}
