package com.lxq.cloud.module.game.controller;

import com.lxq.cloud.module.game.dto.NmsActionRequest;
import com.lxq.cloud.module.game.dto.NmsCreateRoomRequest;
import com.lxq.cloud.module.game.dto.NmsReplyRequest;
import com.lxq.cloud.module.game.dto.InviteRequest;
import com.lxq.cloud.module.game.dto.RoomMessageRequest;
import com.lxq.cloud.module.game.dto.RoomNoRequest;
import com.lxq.cloud.module.game.nms.card.NmsCardRegistry;
import com.lxq.cloud.module.game.nms.engine.NmsSkillRegistry;
import com.lxq.cloud.module.game.service.NmsRealtimeService;
import com.lxq.cloud.module.game.service.NmsRoomService;
import com.lxq.cloud.module.game.service.GameUserStatService;
import com.lxq.cloud.module.game.vo.DdzLeaderboardItemVO;
import com.lxq.cloud.module.game.vo.DdzMyStatVO;
import com.lxq.cloud.module.game.vo.GamePageResult;
import com.lxq.cloud.module.game.vo.NmsInviteVO;
import com.lxq.cloud.module.game.vo.NmsMoveVO;
import com.lxq.cloud.module.game.vo.NmsRematchVO;
import com.lxq.cloud.module.game.vo.NmsRoomItemVO;
import com.lxq.cloud.module.game.vo.NmsRoomMessageVO;
import com.lxq.cloud.module.game.vo.NmsSkillVO;
import com.lxq.cloud.module.game.vo.NmsStateVO;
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

/**
 * 牛马杀门户接口（房间生命周期/机器人/邀请/动作/应答/聊天/大厅/历史/牌库与技能查询）。
 * 动作为 WS nms_action 帧主通道的 REST 备用（弱网兜底），两端共用同一 service。
 * 不使用 @Log（对局交互高频，正文无审计价值，与五子棋/斗地主/IM 同款取舍）。
 *
 * @author lxq
 */
@RestController
@RequestMapping("/api/game/nms")
@RequiresLogin
@RequiredArgsConstructor
@Tag(name = "牛马杀（需登录）", description = "4~8 人职场身份推理卡牌：房间/机器人/身份/攻击防御/绩效/战绩")
public class NmsController
{
    private final NmsRoomService roomService;

    private final NmsRealtimeService realtimeService;

    private final GameUserStatService statService;

    // ==================== 房间生命周期 ====================

    @PostMapping("/rooms")
    @Operation(summary = "创建房间（playerMode 4~8；withBots=true 机器人补满直接开局）")
    public R<NmsStateVO> createRoom(@RequestBody NmsCreateRoomRequest request)
    {
        NmsRoomService.NmsOutcome outcome = realtimeService.createRoom(SecurityUtils.getUserId(), request);
        return R.ok(outcome.states.get(SecurityUtils.getUserId()));
    }

    @GetMapping("/rooms/open")
    @Operation(summary = "大厅开放房间（未开局可加入）")
    public R<List<NmsRoomItemVO>> openRooms()
    {
        return R.ok(roomService.openRooms(SecurityUtils.getUserId()));
    }

    @GetMapping("/rooms/active")
    @Operation(summary = "我参与的未结束房间")
    public R<List<NmsRoomItemVO>> activeRooms()
    {
        return R.ok(roomService.myActiveRooms(SecurityUtils.getUserId()));
    }

    @PostMapping("/rooms/join-by-no")
    @Operation(summary = "按房间号加入")
    public R<NmsStateVO> joinByNo(@Valid @RequestBody RoomNoRequest request)
    {
        NmsRoomService.NmsOutcome outcome = realtimeService.joinByNo(SecurityUtils.getUserId(), request.getRoomNo());
        return R.ok(outcome.states.get(SecurityUtils.getUserId()));
    }

    @PostMapping("/rooms/{roomId}/join")
    @Operation(summary = "大厅直接加入")
    public R<NmsStateVO> join(@PathVariable Long roomId,
                              @RequestParam(defaultValue = "false") boolean viaLink)
    {
        NmsRoomService.NmsOutcome outcome = realtimeService.joinRoom(SecurityUtils.getUserId(), roomId, viaLink);
        return R.ok(outcome.states.get(SecurityUtils.getUserId()));
    }

    @PostMapping("/rooms/{roomId}/bots")
    @Operation(summary = "房主添加机器人（WAITING 期）")
    public R<NmsStateVO> addBot(@PathVariable Long roomId,
            @RequestBody(required = false) java.util.Map<String, String> body)
    {
        String botLevel = body == null ? null : body.get("botLevel");
        NmsRoomService.NmsOutcome outcome = realtimeService.addBot(SecurityUtils.getUserId(), roomId, botLevel);
        return R.ok(outcome.states.get(SecurityUtils.getUserId()));
    }

    @DeleteMapping("/rooms/{roomId}/bots/{seatNo}")
    @Operation(summary = "房主移除机器人（WAITING 期）")
    public R<NmsStateVO> removeBot(@PathVariable Long roomId, @PathVariable Integer seatNo)
    {
        NmsRoomService.NmsOutcome outcome = realtimeService.removeBot(SecurityUtils.getUserId(), roomId, seatNo);
        return R.ok(outcome.states.get(SecurityUtils.getUserId()));
    }

    @PostMapping("/rooms/{roomId}/start")
    @Operation(summary = "房主开始游戏（已入座 4~8 人即可）")
    public R<NmsStateVO> start(@PathVariable Long roomId)
    {
        NmsRoomService.NmsOutcome outcome = realtimeService.startGame(SecurityUtils.getUserId(), roomId);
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
    public R<NmsInviteVO> invite(@PathVariable Long roomId, @Valid @RequestBody InviteRequest request)
    {
        return R.ok(realtimeService.invite(SecurityUtils.getUserId(), roomId, request.getInviteeId()).invite());
    }

    @GetMapping("/invites/pending")
    @Operation(summary = "我收到的待响应牛马杀邀请")
    public R<List<NmsInviteVO>> pendingInvites()
    {
        return R.ok(roomService.pendingInvites(SecurityUtils.getUserId()));
    }

    @PostMapping("/invites/{inviteId}/accept")
    @Operation(summary = "接受邀请即入座")
    public R<NmsStateVO> acceptInvite(@PathVariable Long inviteId)
    {
        NmsRoomService.NmsOutcome outcome = realtimeService.acceptInvite(SecurityUtils.getUserId(), inviteId);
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
    public R<NmsStateVO> detail(@PathVariable Long roomId)
    {
        return R.ok(roomService.detail(SecurityUtils.getUserId(), roomId));
    }

    @PostMapping("/rooms/{roomId}/action")
    @Operation(summary = "出牌动作（REST 备用通道：play_card/end/buy_draw/sell_equip/use_skill/trade/borrow）")
    public R<NmsStateVO> action(@PathVariable Long roomId, @RequestBody NmsActionRequest request)
    {
        return R.ok(realtimeService.act(SecurityUtils.getUserId(), roomId, request));
    }

    @PostMapping("/rooms/{roomId}/reply")
    @Operation(summary = "询问应答/收集提交（防御/救援/护盾/反制/投票/选卡/交易等）")
    public R<NmsStateVO> reply(@PathVariable Long roomId, @RequestBody NmsReplyRequest request)
    {
        return R.ok(realtimeService.reply(SecurityUtils.getUserId(), roomId, request));
    }

    @GetMapping("/rooms/{roomId}/moves")
    @Operation(summary = "动作审计时间线（进行中脱敏）")
    public R<List<NmsMoveVO>> moves(@PathVariable Long roomId)
    {
        return R.ok(roomService.roomMoves(SecurityUtils.getUserId(), roomId));
    }

    @PostMapping("/rooms/{roomId}/rematch")
    @Operation(summary = "再来一局（全员确认后自动建新房同座次）")
    public R<NmsRematchVO> rematch(@PathVariable Long roomId)
    {
        return R.ok(realtimeService.rematch(SecurityUtils.getUserId(), roomId));
    }

    // ==================== 聊天 ====================

    @GetMapping("/rooms/{roomId}/messages")
    @Operation(summary = "对局内聊天分页（旧→新）")
    public R<GamePageResult<NmsRoomMessageVO>> messages(@PathVariable Long roomId,
            @RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "20") long pageSize)
    {
        return R.ok(roomService.listRoomMessages(SecurityUtils.getUserId(), roomId, pageNum, pageSize));
    }

    @PostMapping("/rooms/{roomId}/messages")
    @Operation(summary = "对局内发送消息（REST 通道；主通道为 WS room_message 帧）")
    public R<NmsRoomMessageVO> sendMessage(@PathVariable Long roomId,
            @Valid @RequestBody RoomMessageRequest request)
    {
        return R.ok(realtimeService.sendRoomMessage(SecurityUtils.getUserId(), roomId, request.getContent()));
    }

    // ==================== 大厅/历史/战绩/图鉴 ====================

    @GetMapping("/history")
    @Operation(summary = "我的牛马杀历史（已结算，分页）")
    public R<GamePageResult<NmsRoomItemVO>> history(
            @RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "10") long pageSize)
    {
        return R.ok(roomService.myHistory(SecurityUtils.getUserId(), pageNum, pageSize));
    }

    @GetMapping("/stats/me")
    @Operation(summary = "我的战绩（场次/胜场/胜率/胜率名次）")
    public R<DdzMyStatVO> myStats()
    {
        return R.ok(statService.myStat(SecurityUtils.getUserId(), NmsRoomService.TYPE_CODE));
    }

    @GetMapping("/stats/leaderboard")
    @Operation(summary = "战绩排行榜（sortBy：winRate 默认/winGames/totalGames；period=week 只看本周）")
    public R<List<DdzLeaderboardItemVO>> leaderboard(
            @RequestParam(defaultValue = "winRate") String sortBy,
            @RequestParam(defaultValue = "10") int limit,
            @RequestParam(defaultValue = "all") String period)
    {
        return R.ok(statService.leaderboard(NmsRoomService.TYPE_CODE, sortBy, limit, period));
    }

    @GetMapping("/cards")
    @Operation(summary = "卡牌图鉴（108 张注册表全量：名称/描述/花色点数分布规则）")
    public R<List<NmsCardRegistryView>> cards()
    {
        return R.ok(NmsCardRegistry.all().stream()
                .map(def -> new NmsCardRegistryView(def.code(), def.name(), def.type().name(),
                        def.slot() == null ? null : def.slot().name(), def.range(), def.count(),
                        def.description()))
                .toList());
    }

    @GetMapping("/skills")
    @Operation(summary = "常驻技能图鉴（16 个：老板 4/员工 6/高级 6）")
    public R<List<NmsSkillVO>> skills()
    {
        return R.ok(NmsSkillRegistry.all().stream()
                .map(skill -> {
                    String budgetLabel = skill.passive() ? "锁定技"
                            : (skill.budget() < 0 ? "每轮 1 次" : "每局 " + skill.budget() + " 次");
                    return new NmsSkillVO(skill.code(), skill.name(), skill.level(), skill.passive(),
                            budgetLabel, skill.description());
                })
                .toList());
    }

    /** 卡牌图鉴条目 */
    public record NmsCardRegistryView(String code, String name, String type, String slot, Integer range,
            Integer count, String description)
    {
    }
}
