package com.lxq.cloud.module.ai.controller;

import com.lxq.cloud.module.ai.service.AiSqlLogService;
import com.lxq.common.core.domain.R;
import com.lxq.common.core.web.controller.BaseController;
import com.lxq.common.core.web.page.TableDataInfo;
import com.lxq.common.security.annotation.RequiresPermissions;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * NL2SQL 执行审计日志
 *
 * @author lxq
 */
@RestController
@RequestMapping("/sqllog")
public class AiSqlLogController extends BaseController
{
    private final AiSqlLogService sqlLogService;

    public AiSqlLogController(AiSqlLogService sqlLogService)
    {
        this.sqlLogService = sqlLogService;
    }

    @RequiresPermissions("ai:sqllog:list")
    @GetMapping("/list")
    public TableDataInfo list(@RequestParam(value = "userId", required = false) Long userId,
                              @RequestParam(value = "db", required = false) String db,
                              @RequestParam(value = "pageNum", defaultValue = "1") int pageNum,
                              @RequestParam(value = "pageSize", defaultValue = "20") int pageSize)
    {
        TableDataInfo table = new TableDataInfo();
        table.setRows(sqlLogService.page(pageNum, pageSize, userId, db).getRecords());
        table.setTotal(sqlLogService.page(pageNum, pageSize, userId, db).getTotal());
        return table;
    }

    @RequiresPermissions("ai:sqllog:list")
    @GetMapping("/{id}")
    public R get(@PathVariable("id") Long id)
    {
        return R.ok(sqlLogService.getById(id));
    }
}
