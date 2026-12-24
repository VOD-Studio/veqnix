package com.lxq.file.controller;

import com.lxq.common.core.web.domain.AjaxResult;
import com.lxq.common.security.annotation.RequiresPermissions;
import com.lxq.file.service.ImageMaintenance;
import org.springframework.dao.DataAccessException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 单体自动添加 /file 前缀，管理员只操作全局任务，不能传入服务器文件路径。 */
@RestController
@RequestMapping("/images")
public class ImageMaintenanceController
{
    private final ImageMaintenance maintenance;

    public ImageMaintenanceController(ImageMaintenance maintenance)
    {
        this.maintenance = maintenance;
    }

    @RequiresPermissions("system:images:list")
    @GetMapping("/status")
    public AjaxResult status()
    {
        try
        {
            return AjaxResult.success(maintenance.status());
        }
        catch (DataAccessException ex)
        {
            return AjaxResult.error("图片索引暂不可用，请检查数据库和迁移版本");
        }
    }

    @RequiresPermissions("system:images:manage")
    @PostMapping("/{operation:scan|rebuild|retry|pause|resume}")
    public AjaxResult manage(@PathVariable("operation") String operation)
    {
        boolean accepted = switch (operation)
        {
            case "scan" -> maintenance.scan();
            case "rebuild" -> maintenance.rebuild();
            case "retry" -> maintenance.retry();
            case "pause" -> { maintenance.pause(); yield true; }
            case "resume" -> { maintenance.resume(); yield true; }
            default -> throw new IllegalArgumentException("未知图片维护操作");
        };
        return accepted ? AjaxResult.success() : AjaxResult.error("已有图片维护任务，请等待当前任务结束");
    }
}
