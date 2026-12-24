package com.lxq.system.monitor.controller;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import com.lxq.common.core.web.domain.AjaxResult;
import com.lxq.common.security.annotation.RequiresPermissions;
import com.lxq.system.monitor.domain.Server;

/**
 * 服务器监控（CPU/内存/JVM/磁盘实时信息，基于 oshi）。
 * 原微服务分支由 emission-admin 提供，拆除超低排时一并移除——2026-09-15 恢复到 system 模块。
 *
 * @author lxq
 */
@RestController
@RequestMapping("/monitor/server")
public class ServerMonitorController
{
    /** 服务器监控信息（CPU 采样间隔 1 秒） */
    @RequiresPermissions("monitor:server")
    @GetMapping()
    public ResponseEntity<AjaxResult> getInfo() throws Exception
    {
        Server server = new Server();
        server.copyTo();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(AjaxResult.success(server));
    }
}
