package com.lxq.cloud.module.ai.controller;

import com.lxq.cloud.module.ai.service.AiMessageService;
import com.lxq.cloud.module.ai.service.AiSkillService;
import com.lxq.common.core.domain.R;
import com.lxq.common.core.web.controller.BaseController;
import com.lxq.common.security.annotation.RequiresPermissions;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

/**
 * AI 调用统计看板
 *
 * @author lxq
 */
@RestController
@RequestMapping("/dashboard")
public class AiDashboardController extends BaseController
{
    private final AiMessageService messageService;
    private final AiSkillService skillService;

    public AiDashboardController(AiMessageService messageService, AiSkillService skillService)
    {
        this.messageService = messageService;
        this.skillService = skillService;
    }

    @RequiresPermissions("ai:dashboard:list")
    @GetMapping("/tokenByUser")
    public R tokenByUser(@RequestParam(value = "limit", defaultValue = "10") int limit)
    {
        return R.ok(messageService.tokenByUser(limit));
    }

    @RequiresPermissions("ai:dashboard:list")
    @GetMapping("/callsByUser")
    public R callsByUser(@RequestParam(value = "limit", defaultValue = "10") int limit)
    {
        return R.ok(messageService.callsByUser(limit));
    }

    @RequiresPermissions("ai:dashboard:list")
    @GetMapping("/callTrend")
    public R callTrend(@RequestParam(value = "days", defaultValue = "30") int days)
    {
        return R.ok(messageService.callTrend(LocalDate.now().minusDays(days).toString()));
    }

    @RequiresPermissions("ai:dashboard:list")
    @GetMapping("/tokenTrend")
    public R tokenTrend(@RequestParam(value = "days", defaultValue = "30") int days)
    {
        return R.ok(messageService.tokenTrend(LocalDate.now().minusDays(days).toString()));
    }

    @RequiresPermissions("ai:dashboard:list")
    @GetMapping("/hotWords")
    public R hotWords(@RequestParam(value = "topN", defaultValue = "20") int topN)
    {
        return R.ok(skillService.hotWordsWithScore(topN));
    }
}
