package com.lxq.cloud.module.game.controller;

import com.lxq.cloud.module.game.dto.InviteRequest;
import com.lxq.cloud.module.game.dto.WerewolfActionRequest;
import com.lxq.cloud.module.game.dto.WerewolfCreateRoomRequest;
import com.lxq.cloud.module.game.dto.WerewolfJoinByNoRequest;
import com.lxq.cloud.module.game.dto.RoomMessageRequest;
import com.lxq.cloud.module.game.werewolf.engine.WerewolfRuleConfig;
import com.lxq.cloud.module.game.werewolf.enums.WerewolfRole;
import com.lxq.cloud.module.game.service.GameUserStatService;
import com.lxq.cloud.module.game.service.WerewolfRealtimeService;
import com.lxq.cloud.module.game.service.WerewolfRoomService;
import com.lxq.cloud.module.game.vo.DdzLeaderboardItemVO;
import com.lxq.cloud.module.game.vo.DdzMyStatVO;
import com.lxq.cloud.module.game.vo.GamePageResult;
import com.lxq.cloud.module.game.vo.WerewolfInviteVO;
import com.lxq.cloud.module.game.vo.WerewolfMoveVO;
import com.lxq.cloud.module.game.vo.WerewolfRematchVO;
import com.lxq.cloud.module.game.vo.WerewolfRoomItemVO;
import com.lxq.cloud.module.game.vo.WerewolfRoomMessageVO;
import com.lxq.cloud.module.game.vo.WerewolfStateVO;
import com.lxq.common.core.domain.R;
import com.lxq.common.security.annotation.RequiresLogin;
import com.lxq.common.security.utils.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 狼人杀门户接口（房间生命周期/准备/机器人/邀请/动作/聊天/大厅/历史/战绩/板子与角色表）。
 * 动作为 WS werewolf_action 帧主通道的 REST 备用（弱网兜底），两端共用同一 service。
 * 不使用 @Log（对局交互高频，正文无审计价值，与五子棋/斗地主/牛马杀同款取舍）。
 *
 * @author lxq
 */
@RestController
@RequestMapping("/api/game/werewolf")
@RequiresLogin
@RequiredArgsConstructor
@Tag(name = "狼人杀（需登录）", description = "6~12 人社交推理：隐藏身份/夜晚行动/白天发言投票、房间/机器人/战绩")
public class WerewolfController
{
    private final WerewolfRoomService roomService;

    private final WerewolfRealtimeService realtimeService;

    private final GameUserStatService statService;

    // ==================== 房间生命周期 ====================

    @PostMapping("/rooms")
    @Operation(summary = "创建房间（rule 含 includeHonors 等；withBots=true 机器人补满直接开局）")
    public R<WerewolfStateVO> createRoom(@RequestBody(required = false) WerewolfCreateRoomRequest request)
    {
        WerewolfRoomService.WerewolfOutcome outcome = realtimeService.createRoom(SecurityUtils.getUserId(), request);
        return R.ok(outcome.states.get(SecurityUtils.getUserId()));
    }

    @GetMapping("/rooms/open")
    @Operation(summary = "大厅开放房间（未开局可加入）")
    public R<List<WerewolfRoomItemVO>> openRooms()
    {
        return R.ok(roomService.openRooms(SecurityUtils.getUserId()));
    }

    @GetMapping("/rooms/active")
    @Operation(summary = "我参与的未结束房间")
    public R<List<WerewolfRoomItemVO>> activeRooms()
    {
        return R.ok(roomService.myActiveRooms(SecurityUtils.getUserId()));
    }

    @PostMapping("/rooms/join-by-no")
    @Operation(summary = "按房间号加入")
    public R<WerewolfStateVO> joinByNo(@Valid @RequestBody WerewolfJoinByNoRequest request)
    {
        WerewolfRoomService.WerewolfOutcome outcome = realtimeService.joinByNo(SecurityUtils.getUserId(), request.getRoomNo());
        return R.ok(outcome.states.get(SecurityUtils.getUserId()));
    }

    @PostMapping("/rooms/{roomId}/join")
    @Operation(summary = "大厅直接加入")
    public R<WerewolfStateVO> join(@PathVariable Long roomId,
                                   @RequestParam(defaultValue = "false") boolean viaLink)
    {
        WerewolfRoomService.WerewolfOutcome outcome = realtimeService.joinRoom(SecurityUtils.getUserId(), roomId, viaLink);
        return R.ok(outcome.states.get(SecurityUtils.getUserId()));
    }

    @PostMapping("/rooms/{roomId}/ready")
    @Operation(summary = "准备/取消准备（仅展示，满员房主即可开始）")
    public R<WerewolfStateVO> ready(@PathVariable Long roomId, @RequestBody(required = false) Map<String, Boolean> body)
    {
        boolean ready = body == null || body.get("ready") == null || body.get("ready");
        WerewolfRoomService.WerewolfOutcome outcome = realtimeService.ready(SecurityUtils.getUserId(), roomId, ready);
        return R.ok(outcome.states.get(SecurityUtils.getUserId()));
    }

    @PostMapping("/rooms/{roomId}/bots")
    @Operation(summary = "房主添加机器人（WAITING 期）")
    public R<WerewolfStateVO> addBot(@PathVariable Long roomId)
    {
        WerewolfRoomService.WerewolfOutcome outcome = realtimeService.addBot(SecurityUtils.getUserId(), roomId);
        return R.ok(outcome.states.get(SecurityUtils.getUserId()));
    }

    @DeleteMapping("/rooms/{roomId}/bots/{seatNo}")
    @Operation(summary = "房主移除机器人（WAITING 期）")
    public R<WerewolfStateVO> removeBot(@PathVariable Long roomId, @PathVariable Integer seatNo)
    {
        WerewolfRoomService.WerewolfOutcome outcome = realtimeService.removeBot(SecurityUtils.getUserId(), roomId, seatNo);
        return R.ok(outcome.states.get(SecurityUtils.getUserId()));
    }

    @PostMapping("/rooms/{roomId}/start")
    @Operation(summary = "房主开始游戏（须满员）")
    public R<WerewolfStateVO> start(@PathVariable Long roomId)
    {
        WerewolfRoomService.WerewolfOutcome outcome = realtimeService.startGame(SecurityUtils.getUserId(), roomId);
        return R.ok(outcome.states.get(SecurityUtils.getUserId()));
    }

    @PostMapping("/rooms/{roomId}/leave")
    @Operation(summary = "退出房间（等待期=释放座位/房主解散；对局期=整房流局不计战绩）")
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

    // ==================== 邀请 ====================

    @PostMapping("/rooms/{roomId}/invite")
    @Operation(summary = "邀请好友入座")
    public R<WerewolfInviteVO> invite(@PathVariable Long roomId, @Valid @RequestBody InviteRequest request)
    {
        return R.ok(realtimeService.invite(SecurityUtils.getUserId(), roomId, request.getInviteeId()).invite());
    }

    @GetMapping("/invites/pending")
    @Operation(summary = "我收到的待响应狼人杀邀请")
    public R<List<WerewolfInviteVO>> pendingInvites()
    {
        return R.ok(roomService.pendingInvites(SecurityUtils.getUserId()));
    }

    @PostMapping("/invites/{inviteId}/accept")
    @Operation(summary = "接受邀请即入座")
    public R<WerewolfStateVO> acceptInvite(@PathVariable Long inviteId)
    {
        WerewolfRoomService.WerewolfOutcome outcome = realtimeService.acceptInvite(SecurityUtils.getUserId(), inviteId);
        return R.ok(outcome.states.get(SecurityUtils.getUserId()));
    }

    @PostMapping("/invites/{inviteId}/reject")
    @Operation(summary = "拒绝邀请")
    public R<Void> rejectInvite(@PathVariable Long inviteId)
    {
        roomService.rejectInvite(SecurityUtils.getUserId(), inviteId);
        return R.ok();
    }

    // ==================== 对局 ====================

    @GetMapping("/rooms/{roomId}")
    @Operation(summary = "房间详情=我的视角脱敏快照（断线重连恢复入口）")
    public R<WerewolfStateVO> detail(@PathVariable Long roomId)
    {
        return R.ok(roomService.detail(SecurityUtils.getUserId(), roomId));
    }

    @PostMapping("/rooms/{roomId}/action")
    @Operation(summary = "动作（REST 备用通道：DISCARD/HU/GANG/PENG/PASS）")
    public R<WerewolfStateVO> action(@PathVariable Long roomId, @RequestBody WerewolfActionRequest request)
    {
        return R.ok(realtimeService.act(SecurityUtils.getUserId(), roomId, request));
    }

    @GetMapping("/rooms/{roomId}/moves")
    @Operation(summary = "动作审计时间线（进行中脱敏）")
    public R<List<WerewolfMoveVO>> moves(@PathVariable Long roomId)
    {
        return R.ok(roomService.roomMoves(SecurityUtils.getUserId(), roomId));
    }

    @PostMapping("/rooms/{roomId}/rematch")
    @Operation(summary = "再来一局（全员确认后自动建新房同座次）")
    public R<WerewolfRematchVO> rematch(@PathVariable Long roomId)
    {
        return R.ok(realtimeService.rematch(SecurityUtils.getUserId(), roomId));
    }

    // ==================== 聊天 ====================

    @GetMapping("/rooms/{roomId}/messages")
    @Operation(summary = "对局内聊天分页（旧→新）")
    public R<GamePageResult<WerewolfRoomMessageVO>> messages(@PathVariable Long roomId,
            @RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "20") long pageSize)
    {
        return R.ok(roomService.listRoomMessages(SecurityUtils.getUserId(), roomId, pageNum, pageSize));
    }

    @PostMapping("/rooms/{roomId}/messages")
    @Operation(summary = "对局内发送消息（REST 通道；主通道为 WS room_message 帧）")
    public R<WerewolfRoomMessageVO> sendMessage(@PathVariable Long roomId,
            @Valid @RequestBody RoomMessageRequest request)
    {
        return R.ok(realtimeService.sendRoomMessage(SecurityUtils.getUserId(), roomId, request.getContent()));
    }

    // ==================== 大厅/历史/战绩/规则 ====================

    @GetMapping("/history")
    @Operation(summary = "我的狼人杀历史（已结算，分页）")
    public R<GamePageResult<WerewolfRoomItemVO>> history(
            @RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "10") long pageSize)
    {
        return R.ok(roomService.myHistory(SecurityUtils.getUserId(), pageNum, pageSize));
    }

    @GetMapping("/stats/me")
    @Operation(summary = "我的战绩（场次/胜场/胜率/胜率名次）")
    public R<DdzMyStatVO> myStats()
    {
        return R.ok(statService.myStat(SecurityUtils.getUserId(), WerewolfRoomService.TYPE_CODE));
    }

    @GetMapping("/stats/leaderboard")
    @Operation(summary = "战绩排行榜（sortBy：winRate 默认/winGames/totalGames；period=week 只看本周）")
    public R<List<DdzLeaderboardItemVO>> leaderboard(
            @RequestParam(defaultValue = "winRate") String sortBy,
            @RequestParam(defaultValue = "10") int limit,
            @RequestParam(defaultValue = "all") String period)
    {
        return R.ok(statService.leaderboard(WerewolfRoomService.TYPE_CODE, sortBy, limit, period));
    }

    @GetMapping("/rules")
    @Operation(summary = "默认规则（创建房间表单展示；不要隐藏规则差异）")
    public R<WerewolfRuleConfig> defaultRule()
    {
        return R.ok(WerewolfRuleConfig.defaults());
    }

    @GetMapping("/roles")
    @Operation(summary = "角色表（编码/中文名/阵营/技能说明；创建弹窗与房间页说明用）")
    public R<List<Map<String, Object>>> roles()
    {
        return R.ok(java.util.Arrays.stream(WerewolfRole.values()).map(role -> Map.<String, Object>of(
                "code", role.name(),
                "label", role.getDisplayName(),
                "camp", role.camp().name(),
                "description", role.getDescription())).toList());
    }
}
