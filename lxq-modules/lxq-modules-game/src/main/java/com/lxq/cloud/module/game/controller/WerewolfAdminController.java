package com.lxq.cloud.module.game.controller;

import com.lxq.cloud.module.game.service.WerewolfAdminService;
import com.lxq.cloud.module.game.vo.GamePageResult;
import com.lxq.cloud.module.game.vo.WerewolfAdminRecordDetailVO;
import com.lxq.cloud.module.game.vo.WerewolfAdminRecordVO;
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
 * 后台狼人杀审计接口（对局记录 + 明细；权限口径复用 game:record:*）。
 *
 * @author lxq
 */
@RestController
@RequestMapping("/api/game/admin")
@RequiresLogin
@RequiredArgsConstructor
@Tag(name = "后台游戏管理（狼人杀）", description = "狼人杀对局审计")
public class WerewolfAdminController
{
    private final WerewolfAdminService werewolfAdminService;

    @GetMapping("/werewolf/records")
    @Operation(summary = "狼人杀记录分页（筛选：状态/结果/人数/玩家/时间范围）")
    @RequiresPermissions("game:record:list")
    public R<GamePageResult<WerewolfAdminRecordVO>> records(
            @RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "10") long pageSize,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String result,
            @RequestParam(required = false) Integer playerCount,
            @RequestParam(required = false) String playerKeyword,
            @RequestParam(required = false) String beginTime,
            @RequestParam(required = false) String endTime)
    {
        return R.ok(werewolfAdminService.records(pageNum, pageSize, status, result, playerCount,
                playerKeyword, beginTime, endTime));
    }

    @GetMapping("/werewolf/records/{roomId}")
    @Operation(summary = "狼人杀对局详情（全员亮身份 + 完整审计时间线）")
    @RequiresPermissions("game:record:query")
    public R<WerewolfAdminRecordDetailVO> detail(@PathVariable Long roomId)
    {
        return R.ok(werewolfAdminService.detail(roomId));
    }
}
