package com.lxq.cloud.module.game.controller;

import com.lxq.cloud.module.game.service.NmsAdminService;
import com.lxq.cloud.module.game.vo.GamePageResult;
import com.lxq.cloud.module.game.vo.NmsAdminRecordDetailVO;
import com.lxq.cloud.module.game.vo.NmsAdminRecordVO;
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
 * 后台牛马杀审计接口（对局记录 + 明细；权限口径复用 game:record:*）。
 *
 * @author lxq
 */
@RestController
@RequestMapping("/api/game/admin")
@RequiresLogin
@RequiredArgsConstructor
@Tag(name = "后台游戏管理（牛马杀）", description = "牛马杀对局审计")
public class NmsAdminController
{
    private final NmsAdminService nmsAdminService;

    @GetMapping("/nms/records")
    @Operation(summary = "牛马杀对局记录分页（筛选：状态/结果/玩家/人数模式/时间范围）")
    @RequiresPermissions("game:record:list")
    public R<GamePageResult<NmsAdminRecordVO>> nmsRecords(
            @RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "10") long pageSize,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String result,
            @RequestParam(required = false) String playerKeyword,
            @RequestParam(required = false) Integer playerMode,
            @RequestParam(required = false) String beginTime,
            @RequestParam(required = false) String endTime)
    {
        return R.ok(nmsAdminService.records(pageNum, pageSize, status, result, playerKeyword, playerMode,
                beginTime, endTime));
    }

    @GetMapping("/nms/records/{roomId}")
    @Operation(summary = "牛马杀对局详情（座位/身份全亮 + 完整审计时间线）")
    @RequiresPermissions("game:record:query")
    public R<NmsAdminRecordDetailVO> nmsDetail(@PathVariable Long roomId)
    {
        return R.ok(nmsAdminService.detail(roomId));
    }
}
