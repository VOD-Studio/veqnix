package com.lxq.monomer.local;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.game.dto.NmsCreateRoomRequest;
import com.lxq.cloud.module.game.service.*;
import com.lxq.cloud.module.im.bot.service.ImGlobalBotGroupMemoryService;
import com.lxq.cloud.module.im.bot.service.ImGlobalBotService;
import com.lxq.cloud.module.im.federation.ImFederationStore;
import com.lxq.cloud.module.im.group.bot.ImGroupBotAiGateway.BotRequest;
import com.lxq.cloud.module.im.group.bot.ImGroupBotAiGateway.GroupScopeTools;
import com.lxq.cloud.module.im.group.bot.ImGroupBotCapability;
import com.lxq.cloud.module.im.group.dto.InviteMembersRequest;
import com.lxq.cloud.module.im.group.dto.UpdateGroupRequest;
import com.lxq.cloud.module.im.group.service.ImGroupService;
import com.lxq.cloud.module.im.group.service.ImGroupMessageService;
import com.lxq.cloud.module.im.service.ImMessageContentValidator;
import com.lxq.cloud.module.im.service.ImMessageService;
import com.lxq.cloud.module.im.mapper.ImUserMapper;
import com.lxq.common.core.exception.ServiceException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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
    private static final Logger log = LoggerFactory.getLogger(GroupBotActions.class);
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
    private final ImGroupMessageService groupMessages;
    private final ImMessageService directMessages;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private ImGlobalBotService globalBotService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private ImGlobalBotGroupMemoryService groupMemoryService;

    @org.springframework.beans.factory.annotation.Autowired
    public GroupBotActions(ImGroupService groups,
            ImUserMapper users,
            StringRedisTemplate redis,
            ObjectMapper json,
            GroupBotProviders media,
            ImGroupMessageService groupMessages,
            ImMessageService directMessages,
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
        this.groupMessages = groupMessages;
        this.directMessages = directMessages;
        this.ddz = ddz;
        this.mahjong = mahjong;
        this.nms = nms;
        this.werewolf = werewolf;
        this.gomoku = gomoku;
    }

    /**
     * Backward-compatible constructor for isolated bot tool tests and integrations
     * that do not publish IM cards.
     */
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
        this(groups, users, redis, json, media, null, null, ddz, mahjong, nms, werewolf, gomoku);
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
        private String confirmationCard;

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

        String result(String generated)
        {
            if (confirmationCard != null) return "@@IM_BOT_CONFIRM_CARD@@" + confirmationCard;
            return outcome == null ? generated : outcome;
        }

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
                    var card = new LinkedHashMap<String,Object>();
                    card.put("token", token);
                    card.put("action", name);
                    card.put("initiatorId", String.valueOf(user));
                    card.put("groupId", String.valueOf(group));
                    card.put("expiresAtMs", System.currentTimeMillis() + 180000L);
                    card.put("title", switch (name) {
                        case "mute" -> "确认禁言";
                        case "unmute" -> "确认解除禁言";
                        case "remove" -> "确认移出群聊";
                        default -> name;
                    });
                    if (args.get("target") instanceof Number target && Set.of("mute","unmute","remove").contains(name))
                    {
                        card.put("targetId", Long.toString(target.longValue()));
                        // Never put the initiator's private remark into a broadcast message.
                        groups.members(user, group).stream()
                                .filter(m -> Objects.equals(m.getUserId(), target.longValue())).findFirst().ifPresent(m -> {
                                    card.put("targetName", m.getGroupNickname() == null || m.getGroupNickname().isBlank()
                                            ? m.getNickName() : m.getGroupNickname());
                                    card.put("targetAvatar", m.getAvatar());
                                    card.put("targetFederationId", m.getFederationId());
                                });
                        if ("mute".equals(name)) card.put("duration", "直到解除禁言");
                    }
                    card.put("preview", preview);
                    card.put("expiresAt", java.time.LocalDateTime.now().plusMinutes(3).toString());
                    card.put("botName", request.botName());
                    confirmationCard = json.writeValueAsString(card);
                }
                catch (Exception ex) { return "无法创建确认请求，本次未执行。"; }
                return "待确认（尚未执行）\n" + preview + "\n仅发起人可在3分钟内发送 @" + request.botName() + " 确认 " + token + "，忽略即可取消。";
            });
        }

        /** 确认码必须来自当前发送者的原始输入，绝不交给模型执行。 */
        String confirm()
        {
            String input = request.userPrompt().strip();
            if (!input.matches("(?:确认|取消) [0-9a-f]{8}")) return null;
            if (ImFederationStore.isShadowId(user)) return "跨站成员不能确认本站操作。";
            String raw = redis.opsForValue().getAndDelete(key(input.substring(3)));
            if (raw == null) return "没有匹配的待确认操作，可能已过期或已执行。";
            try
            {
                if (input.startsWith("取消 ")) return "已取消本次操作。";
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

        // 明确的群管请求只预览，不依赖模型是否选择工具。成员身份仍由群服务核验。
        String moderationPreview()
        {
            String prompt = request.userPrompt().strip();
            if (request.botName() != null && !request.botName().isBlank())
                prompt = prompt.replaceFirst("^@?" + java.util.regex.Pattern.quote(request.botName()), "");
            String text = prompt.replaceAll("[\\s\\p{Z}，,：:。！!]+", "");
            var match = java.util.regex.Pattern.compile("^(?:请|麻烦)?(?:帮我|给我)?(?:把|将)?(.*?)(解除禁言|取消禁言|解禁|禁言|踢出群聊|踢出群|踢出去|踢掉|踢出|踢|移出群聊|移出群|移出|移除)(.*)$").matcher(text);
            if (!match.matches() || text.matches(".*(不要|别踢|别禁|不许|为什么|怎么|如何|能否|[?？]).*")) return null;
            if (globalBotService != null && !globalBotService.isGroupAdminEnabled()) return "群管理功能未开启。";
            String action = switch(match.group(2)) {
                case "解除禁言", "取消禁言", "解禁" -> "unmute";
                case "禁言" -> "mute";
                default -> "remove";
            };
            if (role > 2 || (role != 1 && action.equals("remove"))) return "权限不足，只有群主可移出成员，群主或管理员可禁言。";
            if (text.matches(".*[0-9一二三四五六七八九十半]+(分钟|小时|天|秒).*"))
                return "暂不支持定时禁言。请发送“禁言 @成员”，解除时发送“解禁 @成员”。";
            var targets = scope.mentioned();
            String label = (match.group(1) + match.group(3)).replaceFirst("^@","").replaceFirst("(一下|吧|出群|出去)$","");
            Long target = targets.size() == 1 ? targets.iterator().next()
                    : targets.isEmpty() && !label.isBlank() ? scope.uniqueAlias(label) : null;
            if (target == null) return "请在同一条消息中点选一位目标成员，例如 @" + request.botName() + " 禁言 @成员。";
            return result(administer(action, target, ""));
        }

        @Tool(name="group_administration", description="提议管理操作。action为mute/unmute/remove/rename。target填当前群成员ID。未加@时可按本群唯一匹配的备注、用户昵称、群昵称或账号识别，重名时必须要求用户点选或明确@。改名时target=0并填name。仅群主可移出。")
        public String administer(String action,long target,String name)
        {
            if (role > 2) return "权限不足";
            if ("rename".equals(action) && name != null && !name.isBlank() && name.length() <= 30)
                return propose(action,Map.of("name",name),"群名改为 " + name);
            if (!Set.of("mute","unmute","remove").contains(action) || target == user
                    || !scope.active(target)
                    || (!scope.mentioned().contains(target) && !scope.namedInRequest(target)))
                return "请在同一条消息 @目标成员，或使用本群唯一的备注、昵称、群昵称或账号名称。";
            var member = groups.requireActiveMember(group,target);
            if (member.getRole() <= role || ("remove".equals(action) && role != 1)) return "无权操作此成员。";
            String label = switch(action) { case "remove" -> "移出"; case "mute" -> "禁言"; default -> "解除禁言"; };
            return propose(action,Map.of("target",target),label + "指定成员");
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

        @Tool(name="create_game_room", description="以提问者身份直接开游戏房间并立刻向本群发送可点击加入的游戏邀请卡片/链接（无需二次确认）。当成员要求发游戏链接、开房或拉局游戏时直接调用。game为gomoku(五子棋)、ddz(斗地主)、nms(牛马杀)、mahjong(红中麻将)或werewolf(狼人杀)。players仅斗地主3或4、牛马杀4至8，其余填0。")
        public String game(String game,int players)
        {
            if (globalBotService != null && !globalBotService.isGroupGameEnabled())
            {
                return "机器人代开游戏房间功能已在后台关闭。";
            }
            if (!Set.of("gomoku","ddz","nms","mahjong","werewolf").contains(game)) return "暂不支持此游戏，支持五子棋(gomoku)、斗地主(ddz)、牛马杀(nms)、红中麻将(mahjong)、狼人杀(werewolf)。";
            return once(() -> createAndPublishGroupGameRoom(game, players));
        }

        @Tool(name="remember_group_memory", description="记住或忘掉本群的长期记忆（群规、发言注意事项、长期约定或关键背景信息）。section取 rules(群规与注意事项，仅群主/管理员可改)、facts(关键信息与约定) 或 summary(群定位氛围)；mode取 add(记住) 或 remove(忘掉)；content为具体要记住或移除的一条简洁内容。")
        public String rememberGroupMemory(String section, String mode, String content)
        {
            if (groupMemoryService == null) return "群长期记忆功能暂未就绪。";
            return groupMemoryService.rememberFromConversation(group, user, role, section, mode, content);
        }

        private String createAndPublishGroupGameRoom(String game, int size)
        {
            RoomLink room = switch (game)
            {
                case "gomoku" -> {
                    var state = gomoku.createRoom(user,"gomoku");
                    gomoku.convertToBotOpenRoom(state.getRoomId());
                    yield new RoomLink(state.getRoomId(), state.getRoomNo());
                }
                case "ddz" -> {
                    var created = ddz.createRoom(user,size == 4 ? 4 : 3,null,null);
                    var state = created.getStates().get(user);
                    ddz.convertToBotOpenRoom(state.getRoomId());
                    yield new RoomLink(state.getRoomId(), state.getRoomNo());
                }
                case "mahjong" -> {
                    var created = mahjong.createRoom(user,null);
                    var state = created.states.get(user);
                    mahjong.convertToBotOpenRoom(state.getRoomId());
                    yield new RoomLink(state.getRoomId(), state.getRoomNo());
                }
                case "werewolf" -> {
                    var created = werewolf.createRoom(user,null);
                    var state = created.states.get(user);
                    werewolf.convertToBotOpenRoom(state.getRoomId());
                    yield new RoomLink(state.getRoomId(), state.getRoomNo());
                }
                case "nms" -> {
                    var dto = new NmsCreateRoomRequest();
                    dto.setPlayerMode(size >= 4 && size <= 8 ? size : 4);
                    var created = nms.createRoom(user,dto);
                    var state = created.states.get(user);
                    nms.convertToBotOpenRoom(state.getRoomId());
                    yield new RoomLink(state.getRoomId(), state.getRoomNo());
                }
                default -> throw new IllegalArgumentException();
            };
            boolean cardSent = publishGroupGameCard(room, game, group, request.actionContext().triggerMsgId(),
                    scope.shared() ? scope.sharedHistoryFloor() : null);
            String label = gameName(game);
            return cardSent
                    ? "已开好" + label + "房间，房间号 `" + room.roomNo() + "`，可点击加入的游戏邀请卡片已发到群里，大家直接点卡片就能进房开玩！"
                    : "已开好" + label + "房间（房间号 `" + room.roomNo() + "`），但邀请卡片发送受限，请大家前往游戏大厅输入房间号加入。";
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
            if (Set.of("mute","unmute","remove").contains(plan.action())
                    && globalBotService != null && !globalBotService.isGroupAdminEnabled()) return "群管理功能已关闭，未执行。";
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
                    return createAndPublishGroupGameRoom(game, size);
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
    String createGameRoomDirect(long userId, String game, int players, long triggerMsgId)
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
            RoomLink room = switch (game)
            {
                case "gomoku" -> {
                    var state = gomoku.createRoom(userId, "gomoku");
                    gomoku.convertToBotOpenRoom(state.getRoomId());
                    yield new RoomLink(state.getRoomId(), state.getRoomNo());
                }
                case "ddz" -> {
                    var created = ddz.createRoom(userId, players == 4 ? 4 : 3, null, null);
                    var state = created.getStates().get(userId);
                    ddz.convertToBotOpenRoom(state.getRoomId());
                    yield new RoomLink(state.getRoomId(), state.getRoomNo());
                }
                case "mahjong" -> {
                    var created = mahjong.createRoom(userId, null);
                    var state = created.states.get(userId);
                    mahjong.convertToBotOpenRoom(state.getRoomId());
                    yield new RoomLink(state.getRoomId(), state.getRoomNo());
                }
                case "werewolf" -> {
                    var created = werewolf.createRoom(userId, null);
                    var state = created.states.get(userId);
                    werewolf.convertToBotOpenRoom(state.getRoomId());
                    yield new RoomLink(state.getRoomId(), state.getRoomNo());
                }
                case "nms" -> {
                    var dto = new NmsCreateRoomRequest();
                    dto.setPlayerMode(players >= 4 && players <= 8 ? players : 4);
                    var created = nms.createRoom(userId, dto);
                    var state = created.states.get(userId);
                    nms.convertToBotOpenRoom(state.getRoomId());
                    yield new RoomLink(state.getRoomId(), state.getRoomNo());
                }
                default -> throw new IllegalArgumentException();
            };
            publishDirectGameCard(room, game, userId, triggerMsgId);
            return "已为你开好 " + game + " 房间，房间号：" + room.roomNo() + "，房间链接已发到当前对话。";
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

    private record RoomLink(Long roomId, String roomNo) {}

    private boolean publishGroupGameCard(RoomLink room, String game, long groupId, long triggerMsgId, Long sharedHistoryFloor)
    {
        if (groupMessages == null) return false;
        try
        {
            String content = json.writeValueAsString(Map.of(
                    "roomId", room.roomId(), "roomNo", room.roomNo(), "gameType", game,
                    "gameName", gameName(game), "status", "OPEN"));
            groupMessages.sendBotCard(groupId, ImMessageContentValidator.GAME_INVITE_MESSAGE_TYPE,
                    content, "bot-game-" + triggerMsgId, sharedHistoryFloor);
            return true;
        }
        catch (Exception ex)
        {
            log.warn("发送群聊游戏邀请卡片失败 groupId={} roomId={} err={}", groupId, room.roomId(), ex.getMessage());
            return false;
        }
    }

    private void publishDirectGameCard(RoomLink room, String game, long userId, long triggerMsgId)
    {
        if (directMessages == null) return;
        try
        {
            Long botId = globalBotService == null ? null : globalBotService.getBotUserId();
            if (botId == null) return;
            String content = json.writeValueAsString(Map.of(
                    "roomId", room.roomId(), "roomNo", room.roomNo(), "gameType", game,
                    "gameName", gameName(game), "status", "OPEN"));
            directMessages.sendSystemMessage(botId, userId, ImMessageContentValidator.GAME_INVITE_MESSAGE_TYPE,
                    content, "gbot-game-" + triggerMsgId);
        }
        catch (Exception ex)
        {
            log.warn("发送私聊游戏邀请卡片失败 userId={} roomId={} err={}", userId, room.roomId(), ex.getMessage());
        }
    }

    private String gameName(String game)
    {
        return switch (game) {
            case "gomoku" -> "五子棋";
            case "ddz" -> "斗地主";
            case "mahjong" -> "红中麻将";
            case "werewolf" -> "狼人杀";
            case "nms" -> "牛马杀";
            default -> "游戏房间";
        };
    }
}
