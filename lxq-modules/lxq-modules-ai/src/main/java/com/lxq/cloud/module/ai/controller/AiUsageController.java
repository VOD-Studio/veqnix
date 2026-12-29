package com.lxq.cloud.module.ai.controller;

import com.lxq.cloud.module.ai.mapper.AiUsageMapper.Limits;
import com.lxq.cloud.module.ai.service.AiUsageService;
import com.lxq.common.core.domain.R;
import com.lxq.common.security.annotation.RequiresPermissions;
import com.lxq.common.security.utils.SecurityUtils;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/model/usage")
public class AiUsageController
{
    private final AiUsageService service;

    public AiUsageController(AiUsageService service)
    {
        this.service = service;
    }

    @RequiresPermissions("ai:model:list")
    @GetMapping
    public R<?> usage(@RequestParam(value="refresh", defaultValue="false") boolean refresh, HttpServletResponse response)
    {
        response.setHeader("Cache-Control", "no-store");
        if (!SecurityUtils.isAdmin()) return R.fail("仅站点管理员可以查看模型用量");
        return R.ok(service.report(refresh));
    }

    @RequiresPermissions("ai:model:edit")
    @PutMapping("/limits")
    public R<?> limits(@RequestBody Limits limits)
    {
        if (!SecurityUtils.isAdmin()) return R.fail("仅站点管理员可以设置预算");
        service.save(limits);
        return R.ok();
    }
}
