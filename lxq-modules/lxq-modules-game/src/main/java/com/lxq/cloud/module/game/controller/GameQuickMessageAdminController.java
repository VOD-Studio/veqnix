package com.lxq.cloud.module.game.controller;

import com.lxq.cloud.module.game.dto.GameQuickMessageSaveRequest;
import com.lxq.cloud.module.game.service.GameQuickMessageService;
import com.lxq.cloud.module.game.vo.GamePageResult;
import com.lxq.cloud.module.game.vo.GameQuickMessageVO;
import com.lxq.common.core.domain.R;
import com.lxq.common.log.annotation.Log;
import com.lxq.common.log.enums.BusinessType;
import com.lxq.common.security.annotation.RequiresLogin;
import com.lxq.common.security.annotation.RequiresPermissions;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 后台游戏快捷消息管理。 */
@RestController
@RequestMapping("/api/game/admin/quick-messages")
@RequiresLogin
@RequiredArgsConstructor
@Tag(name = "后台游戏快捷消息管理", description = "按游戏隔离维护房间聊天常用语")
public class GameQuickMessageAdminController
{
    private final GameQuickMessageService quickMessageService;

    @GetMapping
    @RequiresPermissions("game:quick:list")
    @Operation(summary = "快捷消息分页列表")
    public R<GamePageResult<GameQuickMessageVO>> list(
            @RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "10") long pageSize,
            @RequestParam(required = false) String gameType,
            @RequestParam(required = false) String content,
            @RequestParam(required = false) Integer enabled)
    {
        return R.ok(quickMessageService.adminPage(pageNum, pageSize, gameType, content, enabled));
    }

    @PostMapping
    @RequiresPermissions("game:quick:add")
    @Log(title = "游戏快捷消息", businessType = BusinessType.INSERT)
    @Operation(summary = "新增快捷消息")
    public R<GameQuickMessageVO> create(@Valid @RequestBody GameQuickMessageSaveRequest request)
    {
        return R.ok(quickMessageService.create(request));
    }

    @PutMapping("/{id}")
    @RequiresPermissions("game:quick:edit")
    @Log(title = "游戏快捷消息", businessType = BusinessType.UPDATE)
    @Operation(summary = "修改快捷消息")
    public R<GameQuickMessageVO> update(@PathVariable Long id,
            @Valid @RequestBody GameQuickMessageSaveRequest request)
    {
        return R.ok(quickMessageService.update(id, request));
    }

    @DeleteMapping("/{ids}")
    @RequiresPermissions("game:quick:remove")
    @Log(title = "游戏快捷消息", businessType = BusinessType.DELETE)
    @Operation(summary = "批量删除快捷消息")
    public R<Void> delete(@PathVariable List<Long> ids)
    {
        quickMessageService.delete(ids);
        return R.ok();
    }
}
