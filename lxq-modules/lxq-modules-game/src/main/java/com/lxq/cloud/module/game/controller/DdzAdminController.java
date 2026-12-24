package com.lxq.cloud.module.game.controller;

import com.lxq.cloud.module.game.service.DdzAdminService;
import com.lxq.cloud.module.game.service.GameUserStatService;
import com.lxq.cloud.module.game.vo.DdzAdminRecordDetailVO;
import com.lxq.cloud.module.game.vo.DdzAdminRecordVO;
import com.lxq.cloud.module.game.vo.DdzLeaderboardItemVO;
import com.lxq.cloud.module.game.vo.GamePageResult;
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
 * 后台游戏管理接口（斗地主对局审计 + 全游戏战绩排行）。
 * 查询类操作，不落 @Log（与五子棋审计端点同款取舍）。
 *
 * @author lxq
 */
@RestController
@RequestMapping("/api/game/admin")
@RequiresLogin
@RequiredArgsConstructor
@Tag(name = "后台游戏管理（斗地主）", description = "斗地主对局审计与战绩排行")
public class DdzAdminController
{
    private final DdzAdminService ddzAdminService;

    private final GameUserStatService statService;

    @GetMapping("/ddz/records")
    @Operation(summary = "斗地主对局记录分页（筛选：状态/结果/玩家/人数模式/时间范围）")
    @RequiresPermissions("game:record:list")
    public R<GamePageResult<DdzAdminRecordVO>> ddzRecords(
            @RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "10") long pageSize,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String result,
            @RequestParam(required = false) String playerKeyword,
            @RequestParam(required = false) Integer playerMode,
            @RequestParam(required = false) String beginTime,
            @RequestParam(required = false) String endTime)
    {
        return R.ok(ddzAdminService.records(pageNum, pageSize, status, result, playerKeyword, playerMode,
                beginTime, endTime));
    }

    @GetMapping("/ddz/records/{roomId}")
    @Operation(summary = "斗地主对局详情（座位/角色/胜负 + 完整动作时间线 + 原始发牌数据）")
    @RequiresPermissions("game:record:query")
    public R<DdzAdminRecordDetailVO> ddzDetail(@PathVariable Long roomId)
    {
        return R.ok(ddzAdminService.detail(roomId));
    }

    @GetMapping("/stats")
    @Operation(summary = "全平台战绩排行分页（gameType：ddz/gomoku；排序：winRate 默认/winGames/totalGames）")
    @RequiresPermissions("game:stats:list")
    public R<GamePageResult<DdzLeaderboardItemVO>> stats(
            @RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "10") long pageSize,
            @RequestParam(required = false) String gameType,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "winRate") String sortBy)
    {
        return R.ok(statService.adminStats(pageNum, pageSize, gameType, keyword, sortBy));
    }
}
