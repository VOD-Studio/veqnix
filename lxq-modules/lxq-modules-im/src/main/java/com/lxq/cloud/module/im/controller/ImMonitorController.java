package com.lxq.cloud.module.im.controller;

import com.lxq.cloud.module.im.service.ImMonitorService;
import com.lxq.cloud.module.im.vo.ImMonitorConversationVO;
import com.lxq.cloud.module.im.vo.ImMonitorGroupVO;
import com.lxq.cloud.module.im.vo.ImMonitorMessageVO;
import com.lxq.cloud.module.im.vo.ImMonitorUserVO;
import com.lxq.cloud.module.im.vo.ImPageResult;
import com.lxq.common.core.domain.R;
import com.lxq.common.security.annotation.RequiresLogin;
import com.lxq.common.security.annotation.RequiresPermissions;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;

/**
 * 管理端聊天审计接口：查看全部用户的一对一会话与消息（后台「聊天记录」页面）。
 * 与门户接口不同，这里不限定当前用户，权限由 im:chat:* 控制。
 * 刻意不加 @Log，避免聊天正文进入操作日志。
 *
 * @author lxq
 */
@RestController
@RequestMapping("/api/im/monitor")
@RequiresLogin
@RequiredArgsConstructor
@Tag(name = "即时聊天审计", description = "管理端全量会话与消息查询")
public class ImMonitorController
{
    private final ImMonitorService monitorService;

    @GetMapping("/users")
    @RequiresPermissions("im:chat:list")
    @Operation(summary = "分页查询用户审计卡片（IM 活跃统计 + 在线状态）")
    public R<ImPageResult<ImMonitorUserVO>> users(
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "12") long pageSize)
    {
        return R.ok(monitorService.users(keyword, pageNum, pageSize));
    }

    @GetMapping("/conversations")
    @RequiresPermissions("im:chat:list")
    @Operation(summary = "分页查询会话（userId 可选过滤该用户参与的会话）")
    public R<ImPageResult<ImMonitorConversationVO>> conversations(
            @RequestParam(required = false) Long userId,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime beginTime,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime endTime,
            @RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "10") long pageSize)
    {
        return R.ok(monitorService.conversations(userId, keyword, beginTime, endTime, pageNum, pageSize));
    }

    @GetMapping("/messages")
    @RequiresPermissions("im:chat:query")
    @Operation(summary = "分页查询会话消息（第1页为最新一页）")
    public R<ImPageResult<ImMonitorMessageVO>> messages(
            @RequestParam Long conversationId,
            @RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "50") long pageSize)
    {
        return R.ok(monitorService.messages(conversationId, pageNum, pageSize));
    }

    @GetMapping("/groups")
    @RequiresPermissions("im:chat:list")
    @Operation(summary = "分页查询群聊审计卡片（含已解散群）")
    public R<ImPageResult<ImMonitorGroupVO>> groups(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime beginTime,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime endTime,
            @RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "12") long pageSize)
    {
        return R.ok(monitorService.groups(keyword, beginTime, endTime, pageNum, pageSize));
    }

    @GetMapping("/groups/messages")
    @RequiresPermissions("im:chat:query")
    @Operation(summary = "分页查询群消息（第1页为最新一页；管理员视角不带入群水位）")
    public R<ImPageResult<ImMonitorMessageVO>> groupMessages(
            @RequestParam Long groupId,
            @RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "50") long pageSize)
    {
        return R.ok(monitorService.groupMessages(groupId, pageNum, pageSize));
    }
}
