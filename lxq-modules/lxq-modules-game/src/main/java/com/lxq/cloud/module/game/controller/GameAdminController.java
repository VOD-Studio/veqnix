package com.lxq.cloud.module.game.controller;

import com.lxq.cloud.module.game.service.GameAdminService;
import com.lxq.cloud.module.game.vo.GamePageResult;
import com.lxq.cloud.module.game.vo.GameRecordDetailVO;
import com.lxq.cloud.module.game.vo.GameRecordVO;
import com.lxq.common.core.domain.R;
import com.lxq.common.security.annotation.RequiresLogin;
import com.lxq.common.security.annotation.RequiresPermissions;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 后台游戏管理接口（管理员审计视角：对局列表/详情/最终棋盘/落子记录）。
 * 查询类操作，不落 @Log（与 IM 审计端点同款取舍）。
 *
 * @author lxq
 */
@RestController
@RequestMapping("/api/game/admin")
@RequiresLogin
@RequiredArgsConstructor
@Tag(name = "后台游戏管理", description = "对局记录审计：列表筛选、详情、最终棋盘与落子回放数据")
public class GameAdminController
{
    private final GameAdminService adminService;

    @GetMapping("/records")
    @Operation(summary = "对局记录分页（筛选：类型/玩家/结果/状态/时间范围）")
    @RequiresPermissions("game:record:list")
    public R<GamePageResult<GameRecordVO>> records(
            @RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "10") long pageSize,
            @RequestParam(required = false) String typeCode,
            @RequestParam(required = false) String playerKeyword,
            @RequestParam(required = false) String result,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String beginTime,
            @RequestParam(required = false) String endTime)
    {
        return R.ok(adminService.records(pageNum, pageSize, typeCode, playerKeyword, result, status,
                beginTime, endTime));
    }

    @GetMapping("/records/{roomId}")
    @Operation(summary = "对局详情（基础信息+双方玩家+最终棋盘+完整落子记录）")
    @RequiresPermissions("game:record:query")
    public R<GameRecordDetailVO> detail(@PathVariable Long roomId)
    {
        return R.ok(adminService.detail(roomId));
    }
}
