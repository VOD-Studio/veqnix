package com.lxq.system.controller;

import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.lxq.common.core.web.domain.AjaxResult;
import com.lxq.common.security.annotation.RequiresLogin;
import com.lxq.common.security.utils.SecurityUtils;
import com.lxq.system.service.IReleaseNoteService;

/** 运行版本探测与登录用户的版本公告。 */
@RestController
@RequestMapping("/release")
public class SysReleaseNoteController
{
    private final IReleaseNoteService releaseNoteService;

    public SysReleaseNoteController(IReleaseNoteService releaseNoteService)
    {
        this.releaseNoteService = releaseNoteService;
    }

    @GetMapping("/version")
    public AjaxResult version()
    {
        return AjaxResult.success(releaseNoteService.getVersion());
    }

    @RequiresLogin
    @GetMapping("/notes")
    public AjaxResult notes()
    {
        return AjaxResult.success(releaseNoteService.listNotes(SecurityUtils.getUserId()));
    }

    @RequiresLogin
    @PostMapping("/notes/{version}/ack")
    public AjaxResult acknowledge(@PathVariable("version") String version)
    {
        int unreadCount = releaseNoteService.acknowledge(SecurityUtils.getUserId(), version);
        return AjaxResult.success(Map.of("unreadCount", unreadCount));
    }
}
