package com.lxq.cloud.module.im.collab.controller;

import com.lxq.cloud.module.im.collab.dto.CreateGroupTaskRequest;
import com.lxq.cloud.module.im.collab.dto.UpdateGroupTaskItemRequest;
import com.lxq.cloud.module.im.collab.service.ImGroupTaskService;
import com.lxq.cloud.module.im.collab.vo.ImGroupTaskVO;
import com.lxq.common.core.domain.R;
import com.lxq.common.log.annotation.Log;
import com.lxq.common.log.enums.BusinessType;
import com.lxq.common.security.annotation.RequiresLogin;
import com.lxq.common.security.utils.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * IM 群任务接口（创建卡片/确认/详情/完结取消）。
 *
 * @author lxq
 */
@RestController
@RequestMapping("/api/im/groups/{groupId}/tasks")
@RequiresLogin
@RequiredArgsConstructor
@Tag(name = "IM 群任务", description = "群任务创建、确认跟踪、提醒与完结")
public class ImGroupTaskController
{
    private final ImGroupTaskService taskService;

    @PostMapping
    @RequiresLogin
    @Log(title = "IM 群任务", businessType = BusinessType.INSERT)
    @Operation(summary = "创建群任务（进聊天流卡片，全员需确认）")
    public R<ImGroupTaskVO> create(@PathVariable Long groupId, @Valid @RequestBody CreateGroupTaskRequest request)
    {
        return R.ok(taskService.create(SecurityUtils.getUserId(), groupId, request));
    }

    @GetMapping
    @RequiresLogin
    @Operation(summary = "本群进行中且需要我确认或参与的任务（新任务在前）")
    public R<List<ImGroupTaskVO>> active(@PathVariable Long groupId)
    {
        return R.ok(taskService.activeTasks(SecurityUtils.getUserId(), groupId));
    }

    @PutMapping("/{taskId}/items/{itemId}")
    @RequiresLogin
    @Log(title = "IM 群任务", businessType = BusinessType.UPDATE)
    @Operation(summary = "勾选或取消勾选清单项（有负责人时仅负责人和创建者可操作）")
    public R<ImGroupTaskVO> updateItem(@PathVariable Long groupId, @PathVariable Long taskId,
                                       @PathVariable Long itemId,
                                       @Valid @RequestBody UpdateGroupTaskItemRequest request)
    {
        return R.ok(taskService.updateItem(SecurityUtils.getUserId(), groupId, taskId, itemId, request.getDone()));
    }

    @PostMapping("/{taskId}/confirm")
    @RequiresLogin
    @Log(title = "IM 群任务", businessType = BusinessType.UPDATE)
    @Operation(summary = "确认群任务（统计实时同步全员）")
    public R<ImGroupTaskVO> confirm(@PathVariable Long groupId, @PathVariable Long taskId)
    {
        return R.ok(taskService.confirm(SecurityUtils.getUserId(), groupId, taskId));
    }

    @GetMapping("/{taskId}")
    @RequiresLogin
    @Operation(summary = "任务详情（确认名单：谁已确认/谁没确认）")
    public R<ImGroupTaskVO> detail(@PathVariable Long groupId, @PathVariable Long taskId)
    {
        return R.ok(taskService.detail(SecurityUtils.getUserId(), groupId, taskId));
    }

    @PostMapping("/{taskId}/finish")
    @RequiresLogin
    @Log(title = "IM 群任务", businessType = BusinessType.UPDATE)
    @Operation(summary = "完结/取消群任务（仅创建者；cancel=true 为取消）")
    public R<ImGroupTaskVO> finish(@PathVariable Long groupId, @PathVariable Long taskId,
                                   @RequestParam(defaultValue = "false") boolean cancel)
    {
        return R.ok(taskService.finish(SecurityUtils.getUserId(), groupId, taskId, cancel));
    }
}
