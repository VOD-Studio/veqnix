package com.lxq.cloud.module.ai.controller;

import com.lxq.cloud.module.ai.entity.AiSkill;
import com.lxq.cloud.module.ai.service.AiSkillService;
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
 * AI 技能管理
 *
 * @author lxq
 */
@RestController
@RequestMapping("/skill")
public class AiSkillController extends BaseController
{
    private final AiSkillService skillService;

    public AiSkillController(AiSkillService skillService)
    {
        this.skillService = skillService;
    }

    @RequiresPermissions("ai:skill:list")
    @GetMapping("/list")
    public TableDataInfo list(@RequestParam(value = "pageNum", defaultValue = "1") int pageNum,
                              @RequestParam(value = "pageSize", defaultValue = "20") int pageSize)
    {
        TableDataInfo table = new TableDataInfo();
        table.setRows(skillService.page(pageNum, pageSize).getRecords());
        table.setTotal(skillService.page(pageNum, pageSize).getTotal());
        return table;
    }

    @RequiresPermissions("ai:skill:list")
    @GetMapping("/{id}")
    public R get(@PathVariable("id") Long id)
    {
        return R.ok(skillService.getById(id));
    }

    @RequiresPermissions("ai:skill:edit")
    @Log(title = "AI技能", businessType = BusinessType.INSERT)
    @PostMapping
    public R add(@RequestBody AiSkill entity)
    {
        skillService.add(entity);
        return R.ok();
    }

    @RequiresPermissions("ai:skill:edit")
    @Log(title = "AI技能", businessType = BusinessType.UPDATE)
    @PutMapping
    public R edit(@RequestBody AiSkill entity)
    {
        skillService.update(entity);
        return R.ok();
    }

    @RequiresPermissions("ai:skill:status")
    @Log(title = "AI技能", businessType = BusinessType.UPDATE)
    @PutMapping("/status/{id}/{status}")
    public R status(@PathVariable("id") Long id, @PathVariable("status") String status)
    {
        skillService.updateStatus(id, status);
        return R.ok();
    }

    @RequiresPermissions("ai:skill:remove")
    @Log(title = "AI技能", businessType = BusinessType.DELETE)
    @DeleteMapping("/{id}")
    public R remove(@PathVariable("id") Long id)
    {
        skillService.delete(id);
        return R.ok();
    }
}
