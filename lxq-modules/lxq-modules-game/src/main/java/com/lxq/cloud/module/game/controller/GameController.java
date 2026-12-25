package com.lxq.cloud.module.game.controller;

import com.lxq.cloud.module.game.service.GamePushService;
import com.lxq.cloud.module.game.service.GameQuickMessageService;
import com.lxq.cloud.module.game.service.GameRoomService;
import com.lxq.cloud.module.game.service.GameUserStatService;
import com.lxq.cloud.module.game.vo.DdzLeaderboardItemVO;
import com.lxq.cloud.module.game.vo.DdzMyStatVO;
import com.lxq.cloud.module.game.vo.GameInviteVO;
import com.lxq.cloud.module.game.vo.GamePageResult;
import com.lxq.cloud.module.game.vo.GameQuickMessageVO;
import com.lxq.cloud.module.game.vo.GameRoomEventVO;
import com.lxq.cloud.module.game.vo.GameRoomVO;
import com.lxq.cloud.module.game.vo.GameTypeVO;
import com.lxq.cloud.module.game.websocket.GameFrameTypes;
import com.lxq.cloud.module.game.websocket.GameSessionRegistry;
import com.lxq.common.core.domain.R;
import com.lxq.common.security.annotation.RequiresLogin;
import com.lxq.common.security.utils.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 游戏通用接口（类型/邀请/历史/进行中）：门户大厅数据源。
 * 不使用 @Log（对局交互高频，正文无审计价值，与 IM 消息接口同款取舍）。
 *
 * @author lxq
 */
@RestController
@RequestMapping("/api/game")
@RequiresLogin
@RequiredArgsConstructor
@Tag(name = "游戏中心（需登录）", description = "游戏类型、对战邀请、我的历史与进行中对局")
public class GameController
{
    private static final String GOMOKU_TYPE_CODE = "gomoku";

    private final GameRoomService roomService;

    private final GameQuickMessageService quickMessageService;

    private final GameUserStatService statService;

    private final GamePushService pushService;

    private final GameSessionRegistry sessionRegistry;

    @GetMapping("/types")
    @Operation(summary = "已开放的游戏类型列表")
    public R<List<GameTypeVO>> types()
    {
        return R.ok(roomService.listEnabledTypes());
    }

    @GetMapping("/gomoku/stats/me")
    @Operation(summary = "我的五子棋战绩（场次、胜场、胜率与胜率榜名次）")
    public R<DdzMyStatVO> gomokuMyStats()
    {
        return R.ok(statService.myStat(SecurityUtils.getUserId(), GOMOKU_TYPE_CODE));
    }

    @GetMapping("/gomoku/stats/leaderboard")
    @Operation(summary = "五子棋战绩排行榜（可按胜率、胜场或总场次排序；period=week 只看本周）")
    public R<List<DdzLeaderboardItemVO>> gomokuLeaderboard(
            @RequestParam(defaultValue = "winRate") String sortBy,
            @RequestParam(defaultValue = "10") int limit,
            @RequestParam(defaultValue = "all") String period)
    {
        return R.ok(statService.leaderboard(GOMOKU_TYPE_CODE, sortBy, limit, period));
    }

    @GetMapping("/quick-messages/{gameType}")
    @Operation(summary = "指定游戏已启用的聊天快捷消息")
    public R<List<GameQuickMessageVO>> quickMessages(@PathVariable String gameType)
    {
        return R.ok(quickMessageService.listEnabled(gameType));
    }

    @GetMapping("/invites/pending")
    @Operation(summary = "我收到的待处理邀请")
    public R<List<GameInviteVO>> pendingInvites()
    {
        return R.ok(roomService.pendingInvites(SecurityUtils.getUserId()));
    }

    @PostMapping("/invites/{inviteId}/accept")
    @Operation(summary = "接受邀请（即自动开局，房主执黑先行）")
    public R<GameRoomVO> acceptInvite(@PathVariable Long inviteId)
    {
        Long userId = SecurityUtils.getUserId();
        var outcome = roomService.acceptInvite(userId, inviteId);
        // 邀请方实时通知 + 双方开局帧（在线直推；离线方已有铃铛兜底）
        GameRoomEventVO event = new GameRoomEventVO();
        event.setRoomId(outcome.getRoom().getRoomId());
        event.setRoomNo(outcome.getRoom().getRoomNo());
        event.setGameType(outcome.getRoom().getGameType());
        event.setAction("invite_accepted");
        event.setActorId(userId);
        pushService.pushInviteHandled(outcome.getRoom().getOwnerId(), GameFrameTypes.INVITE_ACCEPTED, event);
        pushService.pushGameStarted(outcome.getRoom().getBlackPlayerId(),
                outcome.getRoom().getWhitePlayerId(), outcome.getStarted());
        return R.ok(outcome.getRoom());
    }

    @PostMapping("/invites/{inviteId}/reject")
    @Operation(summary = "拒绝邀请（房间回到待邀请）")
    public R<Void> rejectInvite(@PathVariable Long inviteId)
    {
        Long userId = SecurityUtils.getUserId();
        roomService.rejectInvite(userId, inviteId);
        return R.ok();
    }

    @GetMapping("/history")
    @Operation(summary = "我的对局历史（已终局，分页）")
    public R<GamePageResult<GameRoomVO>> history(
            @RequestParam(required = false) String typeCode,
            @RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "10") long pageSize)
    {
        return R.ok(roomService.myHistory(SecurityUtils.getUserId(), typeCode, pageNum, pageSize));
    }

    @GetMapping("/rooms/active")
    @Operation(summary = "我参与的未结束房间（大厅进行中卡片）")
    public R<List<GameRoomVO>> activeRooms()
    {
        return R.ok(roomService.myActiveRooms(SecurityUtils.getUserId()));
    }

    @GetMapping("/rooms/live")
    @Operation(summary = "观战大厅：全部进行中对局分页（含实时观战人数）")
    public R<GamePageResult<GameRoomVO>> liveRooms(
            @RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "10") long pageSize)
    {
        GamePageResult<GameRoomVO> page = roomService.liveRooms(pageNum, pageSize);
        page.getRecords().forEach(room -> room.setWatcherCount(sessionRegistry.watcherCount(room.getRoomId())));
        return R.ok(page);
    }
}
