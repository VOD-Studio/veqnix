package com.lxq.cloud.module.game.controller;

import com.lxq.cloud.module.game.dto.InviteRequest;
import com.lxq.cloud.module.game.dto.MoveRequest;
import com.lxq.cloud.module.game.service.GamePushService;
import com.lxq.cloud.module.game.service.GameRoomService;
import com.lxq.cloud.module.game.vo.GameInviteVO;
import com.lxq.cloud.module.game.vo.GameMoveOutcomeVO;
import com.lxq.cloud.module.game.vo.GameMoveVO;
import com.lxq.cloud.module.game.vo.GameOverVO;
import com.lxq.cloud.module.game.vo.GamePageResult;
import com.lxq.cloud.module.game.vo.GameRematchVO;
import com.lxq.cloud.module.game.vo.GameRoomEventVO;
import com.lxq.cloud.module.game.vo.GameRoomVO;
import com.lxq.cloud.module.game.vo.GameStartedVO;
import com.lxq.cloud.module.game.websocket.GameSessionRegistry;
import com.lxq.common.core.domain.R;
import com.lxq.common.security.annotation.RequiresLogin;
import com.lxq.common.security.utils.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 对局房间接口（创建/邀请/落子/认输/取消/断线判胜/再来一局/详情/落子记录）。
 * 落子为 WS 主通道的 REST 备用通道（弱网/WS 不可用时兜底），两端共用同一 service。
 *
 * @author lxq
 */
@RestController
@RequestMapping("/api/game")
@RequiresLogin
@RequiredArgsConstructor
@Tag(name = "游戏对局（需登录）", description = "房间生命周期与对局操作")
public class GameRoomController
{
    private final GameRoomService roomService;

    private final GamePushService pushService;

    private final GameSessionRegistry sessionRegistry;

    @PostMapping("/{gameType}/rooms")
    @Operation(summary = "创建房间（如 POST /api/game/gomoku/rooms；房主后续执黑先行）")
    public R<GameRoomVO> createRoom(@PathVariable String gameType)
    {
        return R.ok(roomService.createRoom(SecurityUtils.getUserId(), gameType));
    }

    @PostMapping("/rooms/{roomId}/invite")
    @Operation(summary = "邀请对战（同房间同一时刻仅一个待响应邀请）")
    public R<GameInviteVO> invite(@PathVariable Long roomId, @Valid @RequestBody InviteRequest request)
    {
        Long userId = SecurityUtils.getUserId();
        GameInviteVO invite = roomService.invite(userId, roomId, request);
        pushService.pushInviteReceived(request.getInviteeId(), invite);
        return R.ok(invite);
    }

    @PostMapping("/rooms/{roomId}/move")
    @Operation(summary = "落子（REST 备用通道；主通道为 WS game_move 帧）")
    public R<GameMoveOutcomeVO> move(@PathVariable Long roomId, @Valid @RequestBody MoveRequest request)
    {
        Long userId = SecurityUtils.getUserId();
        GameMoveOutcomeVO outcome = roomService.move(userId, roomId, request.getX(), request.getY());
        pushService.pushMoveOutcome(outcome.getMade().getBlackPlayerId(),
                outcome.getMade().getWhitePlayerId(), outcome);
        return R.ok(outcome);
    }

    @PostMapping("/rooms/{roomId}/resign")
    @Operation(summary = "认输（对方胜）")
    public R<GameOverVO> resign(@PathVariable Long roomId)
    {
        Long userId = SecurityUtils.getUserId();
        GameOverVO over = roomService.resign(userId, roomId);
        pushService.pushMoveOutcome(over.getBlackPlayerId(), over.getWhitePlayerId(), buildOverOnly(over));
        return R.ok(over);
    }

    @PostMapping("/rooms/{roomId}/cancel")
    @Operation(summary = "房主取消未开局的房间")
    public R<Void> cancel(@PathVariable Long roomId)
    {
        Long userId = SecurityUtils.getUserId();
        GameRoomEventVO event = roomService.cancelRoom(userId, roomId);
        if (event.getTargetUserId() != null)
        {
            pushService.pushRoomEvent(event.getTargetUserId(), event);
        }
        return R.ok();
    }

    @PostMapping("/rooms/{roomId}/timeout-claim")
    @Operation(summary = "断线判胜申请（对方 game WS 全端断开超阈值方可判胜）")
    public R<GameOverVO> claimTimeout(@PathVariable Long roomId)
    {
        Long userId = SecurityUtils.getUserId();
        GameOverVO over = roomService.claimTimeout(userId, roomId);
        pushService.pushMoveOutcome(over.getBlackPlayerId(), over.getWhitePlayerId(), buildOverOnly(over));
        return R.ok(over);
    }

    @PostMapping("/rooms/{roomId}/rematch")
    @Operation(summary = "再来一局（双方确认后自动建新房，黑白互换）")
    public R<GameRematchVO> rematch(@PathVariable Long roomId)
    {
        Long userId = SecurityUtils.getUserId();
        GameRematchVO rematch = roomService.rematch(userId, roomId);
        // 意愿看板/新房间跳转推双方（在线直推；对方离线时下次进大厅/历史可见新对局）
        pushService.pushRematch(java.util.List.of(rematch.getBlackPlayerId(), rematch.getWhitePlayerId()),
                rematch, rematch.getNewRoomId() != null);
        return R.ok(rematch);
    }

    @GetMapping("/rooms/{roomId}")
    @Operation(summary = "房间详情（含当前棋盘与我的棋色；断线重连恢复入口）")
    public R<GameRoomVO> detail(@PathVariable Long roomId)
    {
        return R.ok(roomService.detail(SecurityUtils.getUserId(), roomId));
    }

    @PostMapping("/rooms/{roomId}/join")
    @Operation(summary = "加入开放房间（机器人发布的空房间首个进入者成为房主）")
    public R<GameRoomVO> join(@PathVariable Long roomId)
    {
        Long userId = SecurityUtils.getUserId();
        GameRoomVO room = roomService.joinRoom(userId, roomId);
        if ("PLAYING".equals(room.getStatus()))
        {
            GameStartedVO started = new GameStartedVO();
            started.setRoomId(room.getRoomId());
            started.setRoomNo(room.getRoomNo());
            started.setGameType(room.getGameType());
            started.setOwnerId(room.getOwnerId());
            started.setBlackPlayerId(room.getBlackPlayerId());
            started.setWhitePlayerId(room.getWhitePlayerId());
            started.setBoardSize(room.getBoardSize());
            started.setCurrentTurn(room.getCurrentTurn());
            started.setStartTime(room.getStartTime());
            pushService.pushGameStarted(room.getBlackPlayerId(), room.getWhitePlayerId(), started);
        }
        return R.ok(room);
    }

    @GetMapping("/rooms/{roomId}/moves")
    @Operation(summary = "房间落子记录（按步数升序，回放用）")
    public R<List<GameMoveVO>> moves(@PathVariable Long roomId)
    {
        return R.ok(roomService.roomMoves(SecurityUtils.getUserId(), roomId));
    }

    @GetMapping("/rooms/{roomId}/messages")
    @Operation(summary = "对局内聊天消息分页（旧→新；对局方与观战者可见）")
    public R<GamePageResult<com.lxq.cloud.module.game.vo.GameRoomMessageVO>> messages(
            @PathVariable Long roomId,
            @RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "20") long pageSize)
    {
        return R.ok(roomService.listRoomMessages(SecurityUtils.getUserId(), roomId, pageNum, pageSize));
    }

    @PostMapping("/rooms/{roomId}/messages")
    @Operation(summary = "对局内发送消息（REST 通道；主通道为 WS room_message 帧）")
    public R<com.lxq.cloud.module.game.vo.GameRoomMessageVO> sendMessage(@PathVariable Long roomId,
            @Valid @RequestBody com.lxq.cloud.module.game.dto.RoomMessageRequest request)
    {
        Long userId = SecurityUtils.getUserId();
        com.lxq.cloud.module.game.vo.GameRoomMessageVO message =
                roomService.sendRoomMessage(userId, roomId, request.getContent());
        // 推送目标取房间双方（观战者经 watch 订阅收到）
        com.lxq.cloud.module.game.entity.GameRoom current = roomService.findRoom(roomId);
        if (current != null)
        {
            pushService.pushRoomMessage(current.getBlackPlayerId(), current.getWhitePlayerId(), message);
        }
        return R.ok(message);
    }

    @GetMapping("/rooms/{roomId}/watchers")
    @Operation(summary = "观战者名单（实时订阅中的用户；watch.ack 帧驱动前端刷新）")
    public R<java.util.List<com.lxq.cloud.module.game.vo.GameWatcherVO>> watchers(@PathVariable Long roomId)
    {
        return R.ok(roomService.listWatcherUsers(SecurityUtils.getUserId(), roomId,
                sessionRegistry.watcherUserIds(roomId)));
    }

    private GameMoveOutcomeVO buildOverOnly(GameOverVO over)
    {
        GameMoveOutcomeVO outcome = new GameMoveOutcomeVO();
        outcome.setOver(over);
        return outcome;
    }
}
