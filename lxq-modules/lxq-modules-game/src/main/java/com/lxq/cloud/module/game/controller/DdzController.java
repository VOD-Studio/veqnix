package com.lxq.cloud.module.game.controller;

import com.lxq.cloud.module.game.dto.DdzActionRequest;
import com.lxq.cloud.module.game.dto.DdzCreateRoomRequest;
import com.lxq.cloud.module.game.dto.InviteRequest;
import com.lxq.cloud.module.game.dto.RoomMessageRequest;
import com.lxq.cloud.module.game.dto.RoomNoRequest;
import com.lxq.cloud.module.game.service.DdzRealtimeService;
import com.lxq.cloud.module.game.service.DdzRoomService;
import com.lxq.cloud.module.game.service.GameUserStatService;
import com.lxq.cloud.module.game.vo.DdzActionOutcome;
import com.lxq.cloud.module.game.vo.DdzHintVO;
import com.lxq.cloud.module.game.vo.DdzInviteVO;
import com.lxq.cloud.module.game.vo.DdzLeaderboardItemVO;
import com.lxq.cloud.module.game.vo.DdzMoveVO;
import com.lxq.cloud.module.game.vo.DdzMyStatVO;
import com.lxq.cloud.module.game.vo.DdzRematchVO;
import com.lxq.cloud.module.game.vo.DdzRoomItemVO;
import com.lxq.cloud.module.game.vo.DdzRoomMessageVO;
import com.lxq.cloud.module.game.vo.DdzStateVO;
import com.lxq.cloud.module.game.vo.GamePageResult;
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
 * 斗地主门户接口（房间生命周期/邀请/对局动作/提示/聊天/大厅/历史/战绩）。
 * 动作为 WS ddz_action 帧主通道的 REST 备用（弱网兜底），两端共用同一 service。
 * 不使用 @Log（对局交互高频，正文无审计价值，与五子棋/IM 同款取舍）。
 *
 * @author lxq
 */
@RestController
@RequestMapping("/api/game/ddz")
@RequiresLogin
@RequiredArgsConstructor
@Tag(name = "斗地主（需登录）", description = "多人牌局：房间/邀请/叫分出牌/战绩排行")
public class DdzController
{
    private final DdzRoomService roomService;

    private final DdzRealtimeService realtimeService;

    private final GameUserStatService statService;

    @PostMapping("/rooms")
    @Operation(summary = "创建房间（3 人一副牌 / 4 人两副牌；创建者 0 号座位）")
    public R<DdzStateVO> createRoom(@Valid @RequestBody DdzCreateRoomRequest request)
    {
        DdzActionOutcome outcome = realtimeService.createRoom(SecurityUtils.getUserId(), request.getPlayerMode(),
                request.getAccessMode(), request.getRounds());
        return R.ok(outcome.getStates().get(SecurityUtils.getUserId()));
    }

    @GetMapping("/rooms/open")
    @Operation(summary = "大厅开放房间（未满员可直接入座）")
    public R<List<DdzRoomItemVO>> openRooms()
    {
        return R.ok(roomService.openRooms(SecurityUtils.getUserId()));
    }

    @GetMapping("/rooms/active")
    @Operation(summary = "我参与的未结束房间（大厅进行中卡片）")
    public R<List<DdzRoomItemVO>> activeRooms()
    {
        return R.ok(roomService.myActiveRooms(SecurityUtils.getUserId()));
    }

    @PostMapping("/rooms/join-by-no")
    @Operation(summary = "按房间号加入")
    public R<DdzStateVO> joinByNo(@Valid @RequestBody RoomNoRequest request)
    {
        DdzActionOutcome outcome = realtimeService.joinByNo(SecurityUtils.getUserId(), request.getRoomNo());
        return R.ok(outcome.getStates().get(SecurityUtils.getUserId()));
    }

    @PostMapping("/rooms/{roomId}/join")
    @Operation(summary = "大厅直接加入（满员自动开局）")
    public R<DdzStateVO> join(@PathVariable Long roomId,
                              @RequestParam(defaultValue = "false") boolean viaLink)
    {
        DdzActionOutcome outcome = realtimeService.joinRoom(SecurityUtils.getUserId(), roomId, viaLink);
        return R.ok(outcome.getStates().get(SecurityUtils.getUserId()));
    }

    @PostMapping("/rooms/{roomId}/leave")
    @Operation(summary = "退出房间（等待期=释放座位/房主解散；叫分期=整房流局不计战绩）")
    public R<Void> leave(@PathVariable Long roomId)
    {
        realtimeService.leaveRoom(SecurityUtils.getUserId(), roomId);
        return R.ok();
    }

    @PostMapping("/rooms/{roomId}/cancel")
    @Operation(summary = "房主取消未开局房间")
    public R<Void> cancel(@PathVariable Long roomId)
    {
        realtimeService.cancelRoom(SecurityUtils.getUserId(), roomId);
        return R.ok();
    }

    @PostMapping("/rooms/{roomId}/invite")
    @Operation(summary = "邀请好友入座（一间房可并存多个待响应邀请）")
    public R<DdzInviteVO> invite(@PathVariable Long roomId, @Valid @RequestBody InviteRequest request)
    {
        return R.ok(realtimeService.invite(SecurityUtils.getUserId(), roomId, request.getInviteeId()));
    }

    @GetMapping("/invites/pending")
    @Operation(summary = "我收到的待响应斗地主邀请")
    public R<List<DdzInviteVO>> pendingInvites()
    {
        return R.ok(roomService.pendingInvites(SecurityUtils.getUserId()));
    }

    @PostMapping("/invites/{inviteId}/accept")
    @Operation(summary = "接受邀请即入座（满员自动开局）")
    public R<DdzStateVO> acceptInvite(@PathVariable Long inviteId)
    {
        DdzActionOutcome outcome = realtimeService.acceptInvite(SecurityUtils.getUserId(), inviteId);
        return R.ok(outcome.getStates().get(SecurityUtils.getUserId()));
    }

    @PostMapping("/invites/{inviteId}/reject")
    @Operation(summary = "拒绝邀请（房间保持等待，房主可再邀他人）")
    public R<Void> rejectInvite(@PathVariable Long inviteId)
    {
        roomService.rejectInvite(SecurityUtils.getUserId(), inviteId);
        return R.ok();
    }

    @GetMapping("/rooms/{roomId}")
    @Operation(summary = "房间详情=我的视角全量快照（断线重连恢复入口）")
    public R<DdzStateVO> detail(@PathVariable Long roomId)
    {
        return R.ok(roomService.detail(SecurityUtils.getUserId(), roomId));
    }

    @GetMapping("/rooms/{roomId}/moves")
    @Operation(summary = "动作记录时间线（进行中 DEAL 只给本人手牌；结算后全员亮牌）")
    public R<List<DdzMoveVO>> moves(@PathVariable Long roomId)
    {
        return R.ok(roomService.roomMoves(SecurityUtils.getUserId(), roomId));
    }

    @PostMapping("/rooms/{roomId}/action")
    @Operation(summary = "对局动作（REST 备用通道：bid/play/pass；主通道为 WS ddz_action 帧）")
    public R<DdzStateVO> action(@PathVariable Long roomId, @RequestBody DdzActionRequest request)
    {
        return R.ok(realtimeService.act(SecurityUtils.getUserId(), roomId, request));
    }

    @PostMapping("/rooms/{roomId}/hint")
    @Operation(summary = "出牌提示（服务端引擎给一手最小压制牌；mustPass=要不起）")
    public R<DdzHintVO> hint(@PathVariable Long roomId)
    {
        return R.ok(roomService.hint(SecurityUtils.getUserId(), roomId));
    }

    @PostMapping("/rooms/{roomId}/resign")
    @Operation(summary = "认输（立即结算：地主认输=农民胜，农民认输=地主胜）")
    public R<DdzStateVO> resign(@PathVariable Long roomId)
    {
        DdzActionOutcome outcome = realtimeService.resign(SecurityUtils.getUserId(), roomId);
        return R.ok(outcome.getStates().get(SecurityUtils.getUserId()));
    }

    @PostMapping("/rooms/{roomId}/rematch")
    @Operation(summary = "再来一局或下一局（全员确认后自动建新房同座次重发牌）")
    public R<DdzRematchVO> rematch(@PathVariable Long roomId)
    {
        return R.ok(realtimeService.rematch(SecurityUtils.getUserId(), roomId));
    }

    @GetMapping("/rooms/{roomId}/messages")
    @Operation(summary = "对局内聊天分页（旧→新）")
    public R<GamePageResult<DdzRoomMessageVO>> messages(@PathVariable Long roomId,
            @RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "20") long pageSize)
    {
        return R.ok(roomService.listRoomMessages(SecurityUtils.getUserId(), roomId, pageNum, pageSize));
    }

    @PostMapping("/rooms/{roomId}/messages")
    @Operation(summary = "对局内发送消息（REST 通道；主通道为 WS room_message 帧）")
    public R<DdzRoomMessageVO> sendMessage(@PathVariable Long roomId,
            @Valid @RequestBody RoomMessageRequest request)
    {
        return R.ok(realtimeService.sendRoomMessage(SecurityUtils.getUserId(), roomId, request.getContent()));
    }

    @GetMapping("/history")
    @Operation(summary = "我的斗地主历史（已结算，分页）")
    public R<GamePageResult<DdzRoomItemVO>> history(
            @RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "10") long pageSize)
    {
        return R.ok(roomService.myHistory(SecurityUtils.getUserId(), pageNum, pageSize));
    }

    @GetMapping("/stats/me")
    @Operation(summary = "我的战绩（场次/胜场/胜率/春天数/胜率名次）")
    public R<DdzMyStatVO> myStats()
    {
        return R.ok(statService.myStat(SecurityUtils.getUserId(), DdzRoomService.TYPE_CODE));
    }

    @GetMapping("/stats/leaderboard")
    @Operation(summary = "战绩排行榜（sortBy：winRate 默认/winGames/totalGames；并列按胜场、场次决胜；period=week 只看本周）")
    public R<List<DdzLeaderboardItemVO>> leaderboard(
            @RequestParam(defaultValue = "winRate") String sortBy,
            @RequestParam(defaultValue = "10") int limit,
            @RequestParam(defaultValue = "all") String period)
    {
        return R.ok(statService.leaderboard(DdzRoomService.TYPE_CODE, sortBy, limit, period));
    }
}
