package com.lxq.cloud.module.game.controller;

import com.lxq.cloud.module.game.service.MahjongAdminService;
import com.lxq.cloud.module.game.vo.GamePageResult;
import com.lxq.cloud.module.game.vo.MahjongAdminRecordDetailVO;
import com.lxq.cloud.module.game.vo.MahjongAdminRecordVO;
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
 * 后台麻将审计接口（对局记录 + 明细；权限口径复用 game:record:*）。
 *
 * @author lxq
 */
@RestController
@RequestMapping("/api/game/admin")
@RequiresLogin
@RequiredArgsConstructor
@Tag(name = "后台游戏管理（红中麻将）", description = "红中麻将对局审计")
public class MahjongAdminController
{
    private final MahjongAdminService mahjongAdminService;

    @GetMapping("/mahjong/records")
    @Operation(summary = "麻将记录分页（筛选：状态/结果/是否含字牌/玩家/时间范围）")
    @RequiresPermissions("game:record:list")
    public R<GamePageResult<MahjongAdminRecordVO>> records(
            @RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "10") long pageSize,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String result,
            @RequestParam(required = false) Integer includeHonors,
            @RequestParam(required = false) String playerKeyword,
            @RequestParam(required = false) String beginTime,
            @RequestParam(required = false) String endTime)
    {
        return R.ok(mahjongAdminService.records(pageNum, pageSize, status, result, includeHonors,
                playerKeyword, beginTime, endTime));
    }

    @GetMapping("/mahjong/records/{roomId}")
    @Operation(summary = "麻将对局详情（四家手牌全亮 + 完整审计时间线）")
    @RequiresPermissions("game:record:query")
    public R<MahjongAdminRecordDetailVO> detail(@PathVariable Long roomId)
    {
        return R.ok(mahjongAdminService.detail(roomId));
    }
}
