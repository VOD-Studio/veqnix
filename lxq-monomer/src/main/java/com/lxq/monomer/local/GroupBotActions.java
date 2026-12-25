package com.lxq.monomer.local;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.game.dto.NmsCreateRoomRequest;
import com.lxq.cloud.module.game.service.*;
import com.lxq.cloud.module.im.bot.service.ImGlobalBotService;
import com.lxq.cloud.module.im.federation.ImFederationStore;
import com.lxq.cloud.module.im.group.bot.ImGroupBotAiGateway.BotRequest;
import com.lxq.cloud.module.im.group.bot.ImGroupBotAiGateway.GroupScopeTools;
import com.lxq.cloud.module.im.group.bot.ImGroupBotCapability;
import com.lxq.cloud.module.im.group.dto.InviteMembersRequest;
import com.lxq.cloud.module.im.group.dto.UpdateGroupRequest;
import com.lxq.cloud.module.im.group.service.ImGroupService;
import com.lxq.cloud.module.im.mapper.ImUserMapper;
import com.lxq.common.core.exception.ServiceException;
import org.springframework.ai.support.ToolCallbacks;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.*;
import java.util.function.Supplier;

/** 模型只选择动作，操作人、群、可操作对象及确认流程由服务器绑定。 */
@Component
public class GroupBotActions
{
    private final ImGroupService groups;
    private final ImUserMapper users;
    private final StringRedisTemplate redis;
    private final ObjectMapper json;
    private final GroupBotProviders media;
    private final DdzRealtimeService ddz;
    private final MahjongRealtimeService mahjong;
    private final NmsRealtimeService nms;
    private final WerewolfRealtimeService werewolf;
    private final GameRoomService gomoku;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private ImGlobalBotService globalBotService;

    public GroupBotActions(ImGroupService groups,
            ImUserMapper users,
            StringRedisTemplate redis,
            ObjectMapper json,
            GroupBotProviders media,
            DdzRealtimeService ddz,
            MahjongRealtimeService mahjong,
            NmsRealtimeService nms,
            WerewolfRealtimeService werewolf,
            GameRoomService gomoku)
    {
        this.groups = groups;
        this.users = users;
        this.redis = redis;
        this.json = json;
        this.media = media;
        this.ddz = ddz;
        this.mahjong = mahjong;
        this.nms = nms;
        this.werewolf = werewolf;
        this.gomoku = gomoku;
    }

    record Plan(String action, Map<String,Object> args, boolean shared, long origin, Integer role) {}

    Turn turn(BotRequest request, GroupScopeTools scope) { return new Turn(request,scope); }

    public final class Turn
    {
        private final BotRequest request;
        private final GroupScopeTools scope;
        private final long user;
        private final long group;
        private final int role;
        private String outcome;
        private boolean consultedSources;

        void consultedSources() { consultedSources = true; }

        Turn(BotRequest request, GroupScopeTools scope)
        {
            this.request = request;
            this.scope = scope;
            user = request.triggerUserId();
            group = request.groupId();
            role = request.actionContext().triggerUserRole();
        }

        List<ToolCallback> callbacks()
        {
            boolean adminOn = globalBotService == null || globalBotService.isGroupAdminEnabled();
            boolean gameOn = globalBotService == null || globalBotService.isGroupGameEnabled();
            return Arrays.stream(ToolCallbacks.from(this))
                    .filter(t -> {
                        String name = t.getToolDefinition().name();
                        if ("group_administration".equals(name)) return role <= 2 && adminOn;
                        if ("invite_group_member".equals(name)) return adminOn;
                        if ("create_game_room".equals(name)) return gameOn;
                        return true;
                    }).toList();
        }

        String result(String generated) { return outcome == null ? generated : outcome; }

        private String once(Supplier<String> run)
        {
            if (outcome != null) return outcome;
            scope.checkCaller();
            if (ImFederationStore.isShadowId(user) || !Objects.equals(groups.requireActiveMember(group,user).getRole(),role))
                return "成员权限发生变化，请重新提问。";
            String key = "im:bot:write:" + group + ":" + request.actionContext().triggerMsgId();
            if (!Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(key,"1",Duration.ofHours(24))))
                return outcome = "这条请求已经处理，请检查群内结果。";
            try { return outcome = run.get(); }
            catch (ServiceException ex) { return outcome = "操作未完成：" + ex.getMessage(); }
            catch (Exception e) { return outcome = "未能确认操作结果，请先核实，避免重复执行。"; }
        }

        private String key(String token) { return "im:bot:approval:" + group + ":" + user + ":" + token; }

        private String propose(String name, Map<String,Object> args, String preview)
        {
            return once(() -> {
                if (preview.length() > 1400 || preview.isBlank()) return "预览超长或为空，请缩短后再试。";
                String token = UUID.randomUUID().toString().substring(0,8);
                try
                {
                    var plan = new Plan(name,args,scope.shared(),request.actionContext().triggerMsgId(),role);
                    redis.opsForValue().set(key(token),json.writeValueAsString(plan),Duration.ofMinutes(3));
                }
                catch (Exception ex) { return "无法创建确认请求，本次未执行。"; }
                return "待确认（尚未执行）\n" + preview + "\n仅发起人可在3分钟内发送 @" + request.botName() + " 确认 " + token + "，忽略即可取消。";
            });
        }

        /** 确认码必须来自当前发送者的原始输入，绝不交给模型执行。 */
        String confirm()
        {
            String input = request.userPrompt().strip();
            if (!input.matches("确认 [0-9a-f]{8}")) return null;
            if (ImFederationStore.isShadowId(user)) return "跨站成员不能确认本站操作。";
            String raw = redis.opsForValue().getAndDelete(key(input.substring(3)));
            if (raw == null) return "没有匹配的待确认操作，可能已过期或已执行。";
            try
            {
                Plan plan = json.readValue(raw,Plan.class);
                if (plan.shared() != scope.shared() || !Objects.equals(plan.role(),role)
                        || plan.origin() >= request.actionContext().triggerMsgId())
                    return "群状态或权限已变化，请重新发起。";
                if (!scope.originalRequestVisible(plan.origin())) return "原请求已撤回或不可见，请重新发起。";
                return once(() -> execute(plan));
            }
            catch (Exception ex) { return "确认请求已失效，请重新发起。"; }
        }

        String invoke(ImGroupBotCapability cap, Map<String,Object> args)
        {
            if (!request.capabilities().contains(cap)) return "此操作不可用。";
            if ("list_group_collab".equals(cap.name()))
            {
                consultedSources();
                return cap.execute(request.actionContext(),args);
            }
            if (!consultedSources && request.actionContext().quotedMsgId() == null
                    && ("create_group_vote".equals(cap.name()) || "create_group_task".equals(cap.name())))
                return once(() -> cap.execute(request.actionContext(),args));
            if ("manage_group_pin".equals(cap.name()))
            {
                Long quoted = request.actionContext().quotedMsgId();
                if (quoted != null) args.put("messageId",quoted);
                if (!(args.get("messageId") instanceof Number target) || target.longValue() <= 0
                        || target.longValue() >= request.actionContext().triggerMsgId()) return "请先引用要操作的消息。";
            }
            if ("update_group_announcement".equals(cap.name()) && !(args.get("content") instanceof String))
                return "缺少公告内容";
            return propose(cap.name(),args,cap.displayLabel() + " " + args);
        }

        @Tool(name="group_administration", description="提议管理操作。action为mute/unmute/remove/rename。人员必须由提问者本条真实@，target填其ID，改名时target=0并填name。仅群主可移出。")
        public String administer(String action,long target,String name)
        {
            if (role > 2) return "权限不足";
            if ("rename".equals(action) && name != null && !name.isBlank() && name.length() <= 30)
                return propose(action,Map.of("name",name),"群名改为 " + name);
            if (!Set.of("mute","unmute","remove").contains(action) || target == user
                    || !scope.mentioned().contains(target) || !scope.active(target)) return "请在同一条消息明确 @目标成员。";
            var member = groups.requireActiveMember(group,target);
            if (member.getRole() <= role || ("remove".equals(action) && role != 1)) return "无权操作此成员。";
            String label = switch(action) { case "remove" -> "移出"; case "mute" -> "禁言"; default -> "解除禁言"; };
            return propose(action,Map.of("target",target),label + " " + groups.members(user,group).stream()
                    .filter(m -> m.getUserId() == target).map(m -> m.getGroupNickname() == null || m.getGroupNickname().isBlank()
                            ? m.getNickName() : m.getGroupNickname()).findFirst().orElse("成员") + "（ID " + target + "）");
        }

        @Tool(name="invite_group_member", description="邀请新成员。必须由提问者明确提供本站用户数字ID，不能凭昵称猜测。")
        public String invite(long userId)
        {
            if (userId <= 0 || ImFederationStore.isShadowId(userId) || scope.active(userId)
                    || !Arrays.asList(request.userPrompt().split("[^0-9]+")).contains(String.valueOf(userId)))
                return "请提供待邀请的本站用户ID。";
            var u = users.selectAvailableUserById(userId);
            if (u == null) return "无法邀请该账号。";
            return propose("invite",Map.of("target",userId),"邀请 " + u.getNickName() + "（ID " + userId + "）加入本群");
        }

        @Tool(name="create_game_room", description="以提问者身份开房并在群中发布房间号。game为gomoku、ddz、nms、mahjong或werewolf。players仅斗地主3或4、牛马杀4至8，其余填0。")
        public String game(String game,int players)
        {
            if (!Set.of("gomoku","ddz","nms","mahjong","werewolf").contains(game)) return "暂不支持此游戏";
            return propose("game",Map.of("game",game,"players",players),"创建游戏房间 " + game + (players > 0 ? "，人数 " + players : ""));
        }

        @Tool(name="generate_group_media", description="按用户明确请求生成图片、视频或语音回复，kind=image/video/voice，content为提示或朗读文本。提交前由本人确认。")
        public String generate(String kind,String content)
        {
            if (!media.configured(kind)) return "此媒体服务尚未配置。";
            if ("voice".equals(kind) && scope.shared()) return "跨站群不支持同步语音。";
            return propose("media",Map.of("kind",kind,"content",content),"调用外部模型生成并发到本群 " + kind + "：" + content);
        }

        private String execute(Plan plan)
        {
            Map<String,Object> a = plan.args();
            long id = ((Number)a.getOrDefault("target",0)).longValue();
            switch (plan.action())
            {
                case "mute", "unmute" -> groups.mute(user,group,id,plan.action().equals("mute"));
                case "remove" -> groups.removeMember(user,group,id);
                case "rename" -> {
                    var dto = new UpdateGroupRequest();
                    dto.setName((String)a.get("name"));
                    groups.updateGroup(user,group,dto);
                }
                case "invite" -> {
                    var dto = new InviteMembersRequest();
                    dto.setMemberIds(List.of(id));
                    groups.invite(user,group,dto);
                }
                case "game" -> {
                    String game = (String)a.get("game");
                    int size = ((Number)a.get("players")).intValue();
                    String room = switch (game)
                    {
                        case "gomoku" -> gomoku.createRoom(user,"gomoku").getRoomNo();
                        case "ddz" -> ddz.createRoom(user,size == 4 ? 4 : 3,null,null).getStates().get(user).getRoomNo();
                        case "mahjong" -> mahjong.createRoom(user,null).states.get(user).getRoomNo();
                        case "werewolf" -> werewolf.createRoom(user,null).states.get(user).getRoomNo();
                        case "nms" -> {
                            var dto = new NmsCreateRoomRequest();
                            dto.setPlayerMode(size >= 4 && size <= 8 ? size : 4);
                            yield nms.createRoom(user,dto).states.get(user).getRoomNo();
                        }
                        default -> throw new IllegalArgumentException();
                    };
                    return "已开好 " + game + " 房间，房间号 " + room + "，欢迎加入。";
                }
                case "media" -> { return media.generate(request,scope,(String)a.get("kind"),(String)a.get("content")); }
                default -> {
                    return request.capabilities().stream().filter(c -> c.name().equals(plan.action())).findFirst()
                            .map(c -> c.execute(request.actionContext(),a)).orElse("该操作已不可用。");
                }
            }
            return "已完成本次群管理操作。";
        }
    }

    /** 供 1v1 全局机器人私聊直接代用户创建游戏房间（遵循后台 feature.group_bot.game.enabled 开关）。 */
    String createGameRoomDirect(long userId, String game, int players)
    {
        if (globalBotService != null && !globalBotService.isGroupGameEnabled())
        {
            return "机器人代开游戏房间功能已在后台关闭。";
        }
        if (!Set.of("gomoku", "ddz", "nms", "mahjong", "werewolf").contains(game))
        {
            return "暂不支持此游戏，支持：gomoku(五子棋)、ddz(斗地主)、nms(牛马杀)、mahjong(红中麻将)、werewolf(狼人杀)。";
        }
        try
        {
            String room = switch (game)
            {
                case "gomoku" -> gomoku.createRoom(userId, "gomoku").getRoomNo();
                case "ddz" -> ddz.createRoom(userId, players == 4 ? 4 : 3, null, null).getStates().get(userId).getRoomNo();
                case "mahjong" -> mahjong.createRoom(userId, null).states.get(userId).getRoomNo();
                case "werewolf" -> werewolf.createRoom(userId, null).states.get(userId).getRoomNo();
                case "nms" -> {
                    var dto = new NmsCreateRoomRequest();
                    dto.setPlayerMode(players >= 4 && players <= 8 ? players : 4);
                    yield nms.createRoom(userId, dto).states.get(userId).getRoomNo();
                }
                default -> throw new IllegalArgumentException();
            };
            return "已为你开好 " + game + " 房间，房间号：" + room + "，可以去游戏页输入房间号开玩啦。";
        }
        catch (ServiceException ex)
        {
            return "开房失败：" + ex.getMessage();
        }
        catch (Exception ex)
        {
            return "开房失败，请稍后重试。";
        }
    }
}
