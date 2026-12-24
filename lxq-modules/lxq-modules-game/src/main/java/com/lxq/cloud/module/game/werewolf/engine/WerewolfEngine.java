package com.lxq.cloud.module.game.werewolf.engine;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.game.werewolf.enums.WerewolfActionType;
import com.lxq.cloud.module.game.werewolf.enums.WerewolfCamp;
import com.lxq.cloud.module.game.werewolf.enums.WerewolfPhase;
import com.lxq.cloud.module.game.werewolf.enums.WerewolfRole;
import com.lxq.common.core.exception.ServiceException;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * 狼人杀规则引擎（内存权威；纯规则，不含持久化与推送）。
 *
 * <p>与斗地主/牛马杀/红中麻将同一套纪律：客户端只发意图，合法性由本引擎权威校验；
 * 任何非法动作抛 {@link ServiceException}（调用方必须丢状态缓存再回滚）；超时与机器人
 * 走 {@link #onTimeout} / BotBrain（经真人同款 {@link #act} 入口，严禁直改状态）。
 *
 * <p>阶段推进：夜晚四步 GUARD→WOLF→SEER→WITCH 在动作路径内连贯推进（缺角色跳过），
 * 女巫步结束即天亮结算（DAWN 不停留），落到 SPEECH/SHOT/终局；白天 SPEECH→VOTE→
 * （放逐/平票）→入夜循环，直到任一阵营达成胜利条件。
 *
 * <p>脱敏纪律：审计与公开日志一律不写角色明文——查验结果/击杀目标等机密只进审计行
 * detailJson，由服务层按查看者身份脱敏后展示。
 *
 * @author lxq
 */
@Slf4j
public final class WerewolfEngine
{
    public static final String AUDIT_START = "START";

    public static final String AUDIT_GUARD = "GUARD";

    public static final String AUDIT_WOLF_KILL = "WOLF_KILL";

    public static final String AUDIT_WOLF_CHAT = "WOLF_CHAT";

    public static final String AUDIT_SEER = "SEER";

    public static final String AUDIT_WITCH_SAVE = "WITCH_SAVE";

    public static final String AUDIT_WITCH_POISON = "WITCH_POISON";

    public static final String AUDIT_WITCH_SKIP = "WITCH_SKIP";

    public static final String AUDIT_DAWN = "DAWN";

    public static final String AUDIT_SPEECH = "SPEECH";

    public static final String AUDIT_VOTE = "VOTE";

    public static final String AUDIT_EXILE = "EXILE";

    public static final String AUDIT_EXILE_TIE = "EXILE_TIE";

    public static final String AUDIT_HUNT = "HUNT";

    public static final String AUDIT_SETTLE = "SETTLE";

    /** 死因：狼人击杀（可被守护/解药救） */
    public static final String CAUSE_WOLF_KILL = "WOLF_KILL";

    /** 死因：女巫毒杀（不可被守护、无法开枪） */
    public static final String CAUSE_POISON = "POISON";

    /** 死因：投票放逐（猎人可开枪） */
    public static final String CAUSE_EXILE = "EXILE";

    /** 死因：猎人枪击（若目标是猎人可接力开枪） */
    public static final String CAUSE_SHOT = "SHOT";

    /** 公开日志环形上限 */
    private static final int LOG_LIMIT = 300;

    /** 发言/狼频道文本上限（与前端输入框一致） */
    public static final int TEXT_MAX = 200;

    private static final ObjectMapper DETAIL_JSON = new ObjectMapper();

    private WerewolfEngine()
    {
    }

    /**
     * 开局：随机洗牌分配身份（狼人+神职+平民），进入第一夜守卫步（缺守卫则狼步）。
     * 审计只记板子构成，绝不记录"谁是什么身份"。
     */
    public static WerewolfStart newGame(long roomId, List<WerewolfSeatInit> seats,
            WerewolfRuleConfig rule, Random random)
    {
        if (seats.size() != rule.getPlayerCount())
        {
            throw new ServiceException("座位数与板子人数不一致");
        }
        WerewolfGameState state = new WerewolfGameState();
        state.setRoomId(roomId);
        state.setRule(rule);
        state.setRandom(random);
        List<WerewolfRole> deck = buildDeck(rule);
        java.util.Collections.shuffle(deck, random);
        List<WerewolfPlayerState> players = new ArrayList<>();
        for (int i = 0; i < seats.size(); i++)
        {
            WerewolfSeatInit init = seats.get(i);
            WerewolfPlayerState player = new WerewolfPlayerState();
            player.setSeatNo(i);
            player.setUserId(init.userId());
            player.setBot(init.bot());
            player.setNickName(init.nickName());
            player.setRole(deck.get(i));
            players.add(player);
        }
        state.setPlayers(players);
        List<WerewolfAudit> audits = new ArrayList<>();
        audits.add(new WerewolfAudit(-1, AUDIT_START, detail(
                Map.of("players", rule.getPlayerCount(), "wolves", rule.getWolfCount(),
                        "gods", godNames(rule))), false));
        enterNight(state, audits, false);
        return new WerewolfStart(state, audits);
    }

    /**
     * 玩家动作入口（锁内调用）：校验阶段与合法性后推进状态，返回本动作路径全部审计行。
     * 一条动作路径可能跨越多个阶段（如女巫用药后直接天亮结算进入发言）。
     */
    public static List<WerewolfAudit> act(WerewolfGameState s, int seat, WerewolfAction action)
    {
        if (s.isFinished())
        {
            throw new ServiceException("对局已结束");
        }
        requireSeat(s, seat);
        if (!canParticipate(s, seat))
        {
            throw new ServiceException("出局玩家无法行动");
        }
        WerewolfActionType type = action.type();
        if (type == null)
        {
            throw new ServiceException("缺少动作类型");
        }
        return applyAction(s, seat, action, false);
    }

    private static boolean canParticipate(WerewolfGameState s, int seat)
    {
        return s.player(seat).isAlive() || (s.getPhase() == WerewolfPhase.SHOT
                && Integer.valueOf(seat).equals(s.getPendingShotSeat()));
    }

    private static List<WerewolfAudit> applyAction(WerewolfGameState s, int seat, WerewolfAction action, boolean auto)
    {
        WerewolfPlayerState player = s.player(seat);
        return switch (s.getPhase())
        {
            case GUARD -> onGuardStep(s, seat, player, action, auto);
            case WOLF -> onWolfStep(s, seat, player, action, auto);
            case SEER -> onSeerStep(s, seat, player, action, auto);
            case WITCH -> onWitchStep(s, seat, player, action, auto);
            case SPEECH -> onSpeechStep(s, seat, player, action, auto);
            case VOTE -> onVoteStep(s, seat, player, action, auto);
            case SHOT -> onShotStep(s, seat, player, action, auto);
        };
    }

    /** 只处理本次到期的动作。进入下一阶段或轮到下一位发言者时，由实时层重新计时。 */
    public static List<WerewolfAudit> onTimeout(WerewolfGameState s)
    {
        return onTimer(s, true);
    }

    public static List<WerewolfAudit> onTimer(WerewolfGameState s, boolean expired)
    {
        List<Integer> pending = pendingSeats(s);
        // 狼人共用一次行动，真人在倒计时内优先决定目标。
        if (!expired && s.getPhase() == WerewolfPhase.WOLF
                && pending.stream().anyMatch(i -> !s.player(i).isBot()))
        {
            return List.of();
        }
        List<WerewolfAudit> audits = new ArrayList<>();
        for (int seat : pending)
        {
            boolean bot = s.player(seat).isBot();
            if (!bot && !expired)
            {
                continue;
            }
            boolean voting = s.getPhase() == WerewolfPhase.VOTE;
            WerewolfAction decision = bot ? WerewolfBotBrain.decide(s, seat) : fallbackFor(s, seat);
            try
            {
                audits.addAll(applyAction(s, seat, decision, true));
            }
            catch (ServiceException exception)
            {
                log.warn("[werewolf] 代打动作被拒绝 roomId={} seat={} action={} reason={}",
                        s.getRoomId(), seat, decision.type(), exception.getMessage());
                audits.addAll(applyAction(s, seat, fallbackFor(s, seat), true));
            }
            if (!voting || s.isFinished() || s.getPhase() != WerewolfPhase.VOTE)
            {
                break;
            }
        }
        return audits;
    }

    /** 当前阶段首个待动作座位（无则 null；独立判空避免 int/Integer 拆箱三元陷阱） */
    public static Integer pendingSeat(WerewolfGameState s)
    {
        List<Integer> seats = pendingSeats(s);
        if (seats.isEmpty())
        {
            return null;
        }
        return seats.get(0);
    }

    /** 当前阶段全部待动作座位（狼步=全部存活狼；投票=未表态的存活玩家） */
    public static List<Integer> pendingSeats(WerewolfGameState s)
    {
        if (s.isFinished())
        {
            return List.of();
        }
        return switch (s.getPhase())
        {
            case GUARD -> single(s.getAliveSeatOfRole(WerewolfRole.GUARD));
            case WOLF -> s.getAliveWolfSeats();
            case SEER -> single(s.getAliveSeatOfRole(WerewolfRole.SEER));
            case WITCH -> single(s.getAliveSeatOfRole(WerewolfRole.WITCH));
            case SPEECH -> s.getCurrentSeat() == null ? List.of() : List.of(s.getCurrentSeat());
            case VOTE -> {
                List<Integer> seats = new ArrayList<>();
                for (int seat : s.getAliveSeats())
                {
                    if (!s.getVotes().containsKey(seat))
                    {
                        seats.add(seat);
                    }
                }
                yield seats;
            }
            case SHOT -> single(s.getPendingShotSeat());
        };
    }

    /** 座位在当前阶段可用的动作类型（ViewBuilder 组装 myOptions；BotBrain 决策依据） */
    public static List<WerewolfActionType> legalActions(WerewolfGameState s, int seat)
    {
        if (s.isFinished() || seat < 0 || seat >= s.playerCount() || !canParticipate(s, seat))
        {
            return List.of();
        }
        return switch (s.getPhase())
        {
            case GUARD -> Integer.valueOf(seat).equals(s.getAliveSeatOfRole(WerewolfRole.GUARD))
                    ? List.of(WerewolfActionType.GUARD) : List.of();
            case WOLF -> s.player(seat).isWolf()
                    ? List.of(WerewolfActionType.WOLF_KILL, WerewolfActionType.WOLF_CHAT) : List.of();
            case SEER -> Integer.valueOf(seat).equals(s.getAliveSeatOfRole(WerewolfRole.SEER))
                    ? List.of(WerewolfActionType.SEER_CHECK, WerewolfActionType.SEER_SKIP) : List.of();
            case WITCH -> witchActions(s, seat);
            case SPEECH -> Integer.valueOf(seat).equals(s.getCurrentSeat())
                    ? List.of(WerewolfActionType.SPEECH_DONE) : List.of();
            case VOTE -> s.getVotes().containsKey(seat)
                    ? List.of() : List.of(WerewolfActionType.VOTE, WerewolfActionType.VOTE_ABSTAIN);
            case SHOT -> Integer.valueOf(seat).equals(s.getPendingShotSeat())
                    ? List.of(WerewolfActionType.HUNTER_SHOT, WerewolfActionType.HUNTER_SKIP) : List.of();
        };
    }

    /** 座位在当前阶段可选的目标座位（含自身规则；空集=无可选目标） */
    public static List<Integer> legalTargets(WerewolfGameState s, int seat)
    {
        if (s.isFinished() || seat < 0 || seat >= s.playerCount() || !canParticipate(s, seat))
        {
            return List.of();
        }
        return switch (s.getPhase())
        {
            case GUARD -> {
                Integer guardSeat = s.getAliveSeatOfRole(WerewolfRole.GUARD);
                if (!Integer.valueOf(seat).equals(guardSeat))
                {
                    yield List.of();
                }
                List<Integer> targets = new ArrayList<>();
                for (int candidate : s.getAliveSeats())
                {
                    if (candidate != s.player(seat).getLastGuardedSeat())
                    {
                        targets.add(candidate);
                    }
                }
                yield targets;
            }
            case WOLF -> s.player(seat).isWolf() ? aliveExcludeWolves(s) : List.of();
            case SEER -> {
                Integer seerSeat = s.getAliveSeatOfRole(WerewolfRole.SEER);
                if (!Integer.valueOf(seat).equals(seerSeat))
                {
                    yield List.of();
                }
                yield aliveExclude(s, seat);
            }
            case WITCH -> witchTargets(s, seat);
            case VOTE -> s.getVotes().containsKey(seat) ? List.of() : s.getAliveSeats();
            case SHOT -> Integer.valueOf(seat).equals(s.getPendingShotSeat()) ? aliveExclude(s, seat) : List.of();
            default -> List.of();
        };
    }

    // ---------------------------------------------------------------- 夜晚四步

    private static List<WerewolfAudit> onGuardStep(WerewolfGameState s, int seat,
            WerewolfPlayerState player, WerewolfAction action, boolean auto)
    {
        Integer guardSeat = s.getAliveSeatOfRole(WerewolfRole.GUARD);
        if (!Integer.valueOf(seat).equals(guardSeat))
        {
            throw new ServiceException("还没轮到守卫行动");
        }
        if (action.type() != WerewolfActionType.GUARD)
        {
            throw new ServiceException("守卫阶段只能执行守护");
        }
        Integer target = action.target();
        if (target != null)
        {
            requireAliveTarget(s, target);
            if (target == player.getLastGuardedSeat())
            {
                throw new ServiceException("不能连续两晚守护同一名玩家");
            }
        }
        player.setLastGuardedSeat(target == null ? -1 : target);
        s.setGuardTarget(target == null ? -1 : target);
        List<WerewolfAudit> audits = new ArrayList<>();
        audits.add(new WerewolfAudit(seat, AUDIT_GUARD,
                detail(Map.of("target", target == null ? -1 : target)), auto));
        toWolfStep(s, audits);
        return audits;
    }

    private static List<WerewolfAudit> onWolfStep(WerewolfGameState s, int seat,
            WerewolfPlayerState player, WerewolfAction action, boolean auto)
    {
        if (!player.isWolf())
        {
            throw new ServiceException("只有狼人可以在夜晚行动");
        }
        if (action.type() == WerewolfActionType.WOLF_CHAT)
        {
            String text = clipText(action.text());
            if (text.isEmpty())
            {
                throw new ServiceException("发言内容不能为空");
            }
            List<WerewolfLog> chats = s.getWolfChats();
            int next = chats.isEmpty() ? 1 : chats.get(chats.size() - 1).getNo() + 1;
            chats.add(new WerewolfLog(next, seat, text));
            while (s.getWolfChats().size() > 50)
            {
                s.getWolfChats().remove(0);
            }
            return List.of(); // 狼频道只随个人快照推送，不写入对局记录。
        }
        if (action.type() != WerewolfActionType.WOLF_KILL)
        {
            throw new ServiceException("狼人阶段只能击杀或私聊");
        }
        Integer target = action.target();
        if (target != null)
        {
            requireAliveTarget(s, target);
            if (s.player(target).isWolf())
            {
                throw new ServiceException("狼人不能击杀同伴");
            }
        }
        s.setWolfTarget(target);
        s.setNightVictim(target);
        List<WerewolfAudit> audits = new ArrayList<>();
        audits.add(new WerewolfAudit(seat, AUDIT_WOLF_KILL,
                detail(Map.of("target", target == null ? -1 : target)), auto));
        toSeerStep(s, audits);
        return audits;
    }

    private static List<WerewolfAudit> onSeerStep(WerewolfGameState s, int seat,
            WerewolfPlayerState player, WerewolfAction action, boolean auto)
    {
        Integer seerSeat = s.getAliveSeatOfRole(WerewolfRole.SEER);
        if (!Integer.valueOf(seat).equals(seerSeat))
        {
            throw new ServiceException("还没轮到预言家行动");
        }
        if (action.type() == WerewolfActionType.SEER_CHECK)
        {
            Integer target = action.target();
            if (target == null)
            {
                throw new ServiceException("请选择要查验的玩家");
            }
            requireAliveTarget(s, target);
            if (target == seat)
            {
                throw new ServiceException("不能查验自己");
            }
            boolean isWolf = s.player(target).isWolf();
            s.setSeerTarget(target);
            s.getSeerChecks().put(target, isWolf);
            List<WerewolfAudit> audits = new ArrayList<>();
            audits.add(new WerewolfAudit(seat, AUDIT_SEER,
                    detail(Map.of("target", target, "wolf", isWolf)), auto));
            toWitchStep(s, audits);
            return audits;
        }
        if (action.type() == WerewolfActionType.SEER_SKIP)
        {
            List<WerewolfAudit> audits = new ArrayList<>();
            audits.add(new WerewolfAudit(seat, AUDIT_SEER,
                    detail(Map.of("skipped", true)), auto));
            toWitchStep(s, audits);
            return audits;
        }
        throw new ServiceException("预言家阶段只能查验或跳过");
    }

    private static List<WerewolfAudit> onWitchStep(WerewolfGameState s, int seat,
            WerewolfPlayerState player, WerewolfAction action, boolean auto)
    {
        Integer witchSeat = s.getAliveSeatOfRole(WerewolfRole.WITCH);
        if (!Integer.valueOf(seat).equals(witchSeat))
        {
            throw new ServiceException("还没轮到女巫行动");
        }
        switch (action.type())
        {
            case WITCH_SAVE -> {
                if (player.isWitchSaveUsed())
                {
                    throw new ServiceException("解药已经用掉了");
                }
                if (s.getNightVictim() == null)
                {
                    throw new ServiceException("昨晚没有人被袭击,无需使用解药");
                }
                if (!Boolean.TRUE.equals(s.getRule().getWitchSelfSave()) && s.getNightVictim() == seat)
                {
                    throw new ServiceException("本局女巫不可自救");
                }
                player.setWitchSaveUsed(true);
                s.setWitchSavedTonight(true);
                List<WerewolfAudit> audits = new ArrayList<>();
                audits.add(new WerewolfAudit(seat, AUDIT_WITCH_SAVE,
                        detail(Map.of("target", s.getNightVictim())), auto));
                resolveNight(s, audits);
                return audits;
            }
            case WITCH_POISON -> {
                if (player.isWitchPoisonUsed())
                {
                    throw new ServiceException("毒药已经用掉了");
                }
                Integer target = action.target();
                if (target == null)
                {
                    throw new ServiceException("请选择要毒杀的玩家");
                }
                requireAliveTarget(s, target);
                player.setWitchPoisonUsed(true);
                s.setWitchPoisonTarget(target);
                List<WerewolfAudit> audits = new ArrayList<>();
                audits.add(new WerewolfAudit(seat, AUDIT_WITCH_POISON,
                        detail(Map.of("target", target)), auto));
                resolveNight(s, audits);
                return audits;
            }
            case WITCH_SKIP -> {
                List<WerewolfAudit> audits = new ArrayList<>();
                audits.add(new WerewolfAudit(seat, AUDIT_WITCH_SKIP, detail(Map.of()), auto));
                resolveNight(s, audits);
                return audits;
            }
            default -> throw new ServiceException("女巫阶段只能用药或跳过");
        }
    }

    // ---------------------------------------------------------------- 白天

    private static List<WerewolfAudit> onSpeechStep(WerewolfGameState s, int seat,
            WerewolfPlayerState player, WerewolfAction action, boolean auto)
    {
        if (!Integer.valueOf(seat).equals(s.getCurrentSeat()))
        {
            throw new ServiceException("还没轮到你发言");
        }
        if (action.type() != WerewolfActionType.SPEECH_DONE)
        {
            throw new ServiceException("发言阶段只能提交发言");
        }
        String text = clipText(action.text());
        List<WerewolfAudit> audits = new ArrayList<>();
        audits.add(new WerewolfAudit(seat, AUDIT_SPEECH, detail(Map.of("text", text)), auto));
        if (!text.isEmpty())
        {
            publicLog(s, seat, (seat + 1) + "号 " + text);
        }
        advanceSpeech(s, audits);
        return audits;
    }

    private static List<WerewolfAudit> onVoteStep(WerewolfGameState s, int seat,
            WerewolfPlayerState player, WerewolfAction action, boolean auto)
    {
        if (s.getVotes().containsKey(seat))
        {
            throw new ServiceException("你已经在本轮投过票了");
        }
        if (action.type() == WerewolfActionType.VOTE)
        {
            Integer target = action.target();
            if (target == null)
            {
                throw new ServiceException("请选择要放逐的玩家");
            }
            requireAliveTarget(s, target);
            s.getVotes().put(seat, target);
            List<WerewolfAudit> audits = new ArrayList<>();
            audits.add(new WerewolfAudit(seat, AUDIT_VOTE,
                    detail(Map.of("target", target)), auto));
            resolveVoteIfComplete(s, audits);
            return audits;
        }
            if (action.type() == WerewolfActionType.VOTE_ABSTAIN)
            {
                s.getVotes().put(seat, -1);
                List<WerewolfAudit> audits = new ArrayList<>();
                audits.add(new WerewolfAudit(seat, AUDIT_VOTE,
                        detail(Map.of("target", -1)), auto));
                resolveVoteIfComplete(s, audits);
                return audits;
            }
        throw new ServiceException("投票阶段只能投票或弃票");
    }

    private static List<WerewolfAudit> onShotStep(WerewolfGameState s, int seat,
            WerewolfPlayerState player, WerewolfAction action, boolean auto)
    {
        if (!Integer.valueOf(seat).equals(s.getPendingShotSeat()))
        {
            throw new ServiceException("当前没有你的开枪窗口");
        }
        if (action.type() == WerewolfActionType.HUNTER_SHOT)
        {
            Integer target = action.target();
            if (target == null)
            {
                throw new ServiceException("请选择要带走的玩家");
            }
            requireAliveTarget(s, target);
            List<WerewolfAudit> audits = new ArrayList<>();
            audits.add(new WerewolfAudit(seat, AUDIT_HUNT,
                    detail(Map.of("shooter", seat, "target", target)), auto));
            resolveShot(s, audits, target, auto);
            return audits;
        }
        if (action.type() == WerewolfActionType.HUNTER_SKIP)
        {
            List<WerewolfAudit> audits = new ArrayList<>();
            audits.add(new WerewolfAudit(seat, AUDIT_HUNT,
                    detail(Map.of("shooter", seat, "target", -1)), auto));
            resolveShot(s, audits, null, auto);
            return audits;
        }
        throw new ServiceException("只能开枪或放弃开枪");
    }

    // ---------------------------------------------------------------- 超时兜底

    /** 阶段兜底动作：守卫不守/狼空刀/预言家不验/女巫不用药/发言过/弃票/猎人不开枪 */
    private static WerewolfAction fallbackFor(WerewolfGameState s, int seat)
    {
        return switch (s.getPhase())
        {
            case GUARD -> WerewolfAction.guard(null);
            case WOLF -> WerewolfAction.wolfKill(null);
            case SEER -> WerewolfAction.seerSkip();
            case WITCH -> WerewolfAction.witchSkip();
            case SPEECH -> WerewolfAction.speechDone("");
            case VOTE -> WerewolfAction.voteAbstain();
            case SHOT -> WerewolfAction.hunterSkip();
        };
    }

    // ---------------------------------------------------------------- 推进

    private static void toWolfStep(WerewolfGameState s, List<WerewolfAudit> audits)
    {
        s.setPhase(WerewolfPhase.WOLF);
        s.setCurrentSeat(null);
        s.setDeadline(nowPlus(s.getRule().getNightSeconds()));
    }

    private static void toSeerStep(WerewolfGameState s, List<WerewolfAudit> audits)
    {
        Integer seerSeat = s.getAliveSeatOfRole(WerewolfRole.SEER);
        if (seerSeat != null)
        {
            s.setPhase(WerewolfPhase.SEER);
            s.setCurrentSeat(seerSeat);
            s.setDeadline(nowPlus(s.getRule().getNightSeconds()));
            return;
        }
        toWitchStep(s, audits);
    }

    private static void toWitchStep(WerewolfGameState s, List<WerewolfAudit> audits)
    {
        Integer witchSeat = s.getAliveSeatOfRole(WerewolfRole.WITCH);
        if (witchSeat != null)
        {
            s.setPhase(WerewolfPhase.WITCH);
            s.setCurrentSeat(witchSeat);
            s.setDeadline(nowPlus(s.getRule().getNightSeconds()));
            return;
        }
        resolveNight(s, audits);
    }

    /**
     * 天亮结算（引擎内同步完成,不停留）：刀杀结算（守卫/解药可挡）+ 毒杀结算（不可挡）→
     * 公告 → 猎人开枪窗口或胜利判定或进入白天发言。
     */
    private static void resolveNight(WerewolfGameState s, List<WerewolfAudit> audits)
    {
        List<Integer> deaths = new ArrayList<>();
        Map<String, Object> causes = new LinkedHashMap<>();
        Integer victim = s.getNightVictim();
        boolean saved = s.isWitchSavedTonight();
        // 守卫只防刀杀（毒不可挡）；guardTarget 为有效座位时才可能挡住，victim 为 null 直接短路
        boolean guarded = victim != null && s.getGuardTarget() == victim;
        if (victim != null && !victim.equals(s.getWitchPoisonTarget()) && !saved && !guarded)
        {
            markDeath(s, victim, CAUSE_WOLF_KILL);
            deaths.add(victim);
            causes.put(String.valueOf(victim), CAUSE_WOLF_KILL);
        }
        Integer poison = s.getWitchPoisonTarget();
        if (poison != null && s.player(poison).isAlive())
        {
            markDeath(s, poison, CAUSE_POISON);
            if (!deaths.contains(poison))
            {
                deaths.add(poison);
                causes.put(String.valueOf(poison), CAUSE_POISON);
            }
        }
        deaths.sort(Integer::compareTo);
        s.setDawnDeaths(deaths);
        if (deaths.isEmpty())
        {
            publicLog(s, -1, "第" + s.getDayNo() + "天天亮:昨晚是平安夜");
        }
        else
        {
            List<String> names = new ArrayList<>();
            for (int seat : deaths)
            {
                names.add((seat + 1) + "号");
            }
            publicLog(s, -1, "第" + s.getDayNo() + "天天亮:昨晚 " + String.join("、", names) + " 出局");
        }
        audits.add(new WerewolfAudit(-1, AUDIT_DAWN,
                detail(Map.of("deaths", deaths, "causes", causes,
                        "peaceful", deaths.isEmpty())), false));
        s.setPendingShotSeat(firstShootableHunter(s, deaths, causes));
        if (s.getPendingShotSeat() != null)
        {
            s.setPhase(WerewolfPhase.SHOT);
            s.setCurrentSeat(s.getPendingShotSeat());
            s.setShotAfterDawn(true);
            s.setDeadline(nowPlus(s.getRule().getNightSeconds()));
            return;
        }
        afterDeathResolved(s, audits, true);
    }

    /** 猎人枪响结算:目标出局(可接力开枪),随后胜利判定并回到白天/夜晚 */
    private static void resolveShot(WerewolfGameState s, List<WerewolfAudit> audits,
            Integer target, boolean auto)
    {
        boolean fromDawn = s.isShotAfterDawn();
        if (target != null)
        {
            markDeath(s, target, CAUSE_SHOT);
            publicLog(s, -1, (s.getPendingShotSeat() + 1) + "号猎人开枪带走了 " + (target + 1) + "号");
        }
        else
        {
            publicLog(s, -1, (s.getPendingShotSeat() + 1) + "号猎人选择放下猎枪");
        }
        s.setPendingShotSeat(null);
        s.setCurrentSeat(null);
        if (target != null && s.player(target).getRole() == WerewolfRole.HUNTER)
        {
            // 枪目标也是猎人(多猎人板子):接力开枪,枪权依旧(死于枪击可以开枪)
            s.setPendingShotSeat(target);
            s.setCurrentSeat(target);
            s.setShotAfterDawn(fromDawn);
            s.setDeadline(nowPlus(s.getRule().getNightSeconds()));
            return;
        }
        s.setShotAfterDawn(false);
        if (checkWin(s, audits))
        {
            return;
        }
        if (fromDawn)
        {
            enterDay(s);
        }
        else
        {
            enterNight(s, audits, true);
        }
    }

    /** 死亡处理完(无枪)后的分叉:胜利判定 → 白天发言 */
    private static void afterDeathResolved(WerewolfGameState s, List<WerewolfAudit> audits,
            boolean fromDawn)
    {
        if (checkWin(s, audits))
        {
            return;
        }
        enterDay(s);
    }

    /** 进入白天发言:起点=首个死亡座位的下一位;平安夜轮换起点 */
    private static void enterDay(WerewolfGameState s)
    {
        int count = s.playerCount();
        List<Integer> deaths = s.getDawnDeaths();
        int start = s.getSpeechStartSeat();
        if (!deaths.isEmpty())
        {
            start = (deaths.get(0) + 1) % count;
        }
        else
        {
            start = (start + 1) % count;
        }
        s.setSpeechStartSeat(start);
        List<Integer> order = new ArrayList<>();
        for (int offset = 0; offset < count; offset++)
        {
            int seat = (start + offset) % count;
            if (s.player(seat).isAlive())
            {
                order.add(seat);
            }
        }
        s.setSpeechOrder(order);
        s.setSpokenSeats(new ArrayList<>());
        s.setPhase(WerewolfPhase.SPEECH);
        s.setCurrentSeat(order.get(0));
        s.setDeadline(nowPlus(s.getRule().getSpeechSeconds()));
        publicLog(s, -1, "第" + s.getDayNo() + "天:请依次发言");
    }

    private static void advanceSpeech(WerewolfGameState s, List<WerewolfAudit> audits)
    {
        Integer current = s.getCurrentSeat();
        if (current != null && !s.getSpokenSeats().contains(current))
        {
            s.getSpokenSeats().add(current);
        }
        List<Integer> order = s.getSpeechOrder();
        int index = order.indexOf(current);
        if (index >= 0 && index + 1 < order.size())
        {
            s.setCurrentSeat(order.get(index + 1));
            s.setDeadline(nowPlus(s.getRule().getSpeechSeconds()));
            return;
        }
        beginVote(s);
    }

    private static void beginVote(WerewolfGameState s)
    {
        s.setVotes(new LinkedHashMap<>());
        s.setPhase(WerewolfPhase.VOTE);
        s.setCurrentSeat(null);
        s.setDeadline(nowPlus(s.getRule().getVoteSeconds()));
        publicLog(s, -1, "第" + s.getDayNo() + "天:开始投票");
    }

    private static void resolveVoteIfComplete(WerewolfGameState s, List<WerewolfAudit> audits)
    {
        if (s.getVotes().size() < s.getAliveSeats().size())
        {
            return;
        }
        resolveVote(s, audits);
    }

    /** 统票:唯一最高票放逐;平票或全弃票无人放逐;放逐后猎人窗口/胜利判定/入夜 */
    private static void resolveVote(WerewolfGameState s, List<WerewolfAudit> audits)
    {
        Map<Integer, Integer> tally = new LinkedHashMap<>();
        for (int target : s.getVotes().values())
        {
            if (target >= 0)
            {
                tally.merge(target, 1, Integer::sum);
            }
        }
        int max = 0;
        for (int count : tally.values())
        {
            max = Math.max(max, count);
        }
        Integer exiled = null;
        if (max > 0)
        {
            List<Integer> top = new ArrayList<>();
            for (Map.Entry<Integer, Integer> entry : tally.entrySet())
            {
                if (entry.getValue() == max)
                {
                    top.add(entry.getKey());
                }
            }
            if (top.size() == 1)
            {
                exiled = top.get(0);
            }
        }
        if (exiled == null)
        {
            publicLog(s, -1, "投票结束:平票,无人被放逐");
            audits.add(new WerewolfAudit(-1, AUDIT_EXILE_TIE,
                    detail(Map.of("tally", tally)), false));
        }
        else
        {
            markDeath(s, exiled, CAUSE_EXILE);
            publicLog(s, -1, "投票结束:" + (exiled + 1) + "号 被放逐出局");
            audits.add(new WerewolfAudit(-1, AUDIT_EXILE,
                    detail(Map.of("seat", exiled, "tally", tally)), false));
        }
        s.getVotes().clear();
        s.setCurrentSeat(null);
        if (exiled != null && s.player(exiled).getRole() == WerewolfRole.HUNTER)
        {
            s.setPendingShotSeat(exiled);
            s.setPhase(WerewolfPhase.SHOT);
            s.setCurrentSeat(exiled);
            s.setShotAfterDawn(false);
            s.setDeadline(nowPlus(s.getRule().getNightSeconds()));
            return;
        }
        if (checkWin(s, audits))
        {
            return;
        }
        enterNight(s, audits, true);
    }

    /**
     * 进入夜晚：advanceDay=false 用于开局第一夜（天数保持 1），
     * true 用于白天结束后的下一夜（天数 +1,清空夜晚临时字段）。
     */
    private static void enterNight(WerewolfGameState s, List<WerewolfAudit> audits,
            boolean advanceDay)
    {
        if (advanceDay)
        {
            s.setDayNo(s.getDayNo() + 1);
        }
        s.setWolfTarget(null);
        s.setGuardTarget(-2);
        s.setSeerTarget(null);
        s.setWitchSavedTonight(false);
        s.setWitchPoisonTarget(null);
        s.setNightVictim(null);
        s.setDawnDeaths(new ArrayList<>());
        s.setVotes(new LinkedHashMap<>());
        s.setSpeechOrder(new ArrayList<>());
        s.setSpokenSeats(new ArrayList<>());
        s.setPendingShotSeat(null);
        s.setShotAfterDawn(false);
        s.setWolfChats(new ArrayList<>());
        Integer guardSeat = s.getAliveSeatOfRole(WerewolfRole.GUARD);
        if (guardSeat != null)
        {
            s.setPhase(WerewolfPhase.GUARD);
            s.setCurrentSeat(guardSeat);
            s.setDeadline(nowPlus(s.getRule().getNightSeconds()));
            return;
        }
        toWolfStep(s, audits);
    }

    // ---------------------------------------------------------------- 胜负

    /**
     * 胜负判定:狼人全部出局→好人胜;存活狼数 ≥ 存活好人数→狼人胜。
     * 返回 true 表示已终局(结算+审计已写入)。
     */
    public static boolean checkWin(WerewolfGameState s, List<WerewolfAudit> audits)
    {
        int wolves = s.getAliveWolfSeats().size();
        int goods = s.getAliveSeats().size() - wolves;
        if (wolves == 0)
        {
            finish(s, audits, WerewolfCamp.GOOD, "狼人全部出局");
            return true;
        }
        if (wolves >= goods)
        {
            finish(s, audits, WerewolfCamp.WOLF, "狼人数量追平好人");
            return true;
        }
        return false;
    }

    private static void finish(WerewolfGameState s, List<WerewolfAudit> audits,
            WerewolfCamp camp, String reason)
    {
        WerewolfSettlement settlement = new WerewolfSettlement();
        settlement.setWinnerCamp(camp);
        settlement.setReason(reason);
        List<WerewolfSettlement.Entry> entries = new ArrayList<>();
        for (WerewolfPlayerState player : s.getPlayers())
        {
            WerewolfSettlement.Entry entry = new WerewolfSettlement.Entry();
            entry.setSeatNo(player.getSeatNo());
            entry.setUserId(player.getUserId());
            entry.setNickName(player.getNickName());
            entry.setBot(player.isBot());
            entry.setRole(player.getRole());
            entry.setAlive(player.isAlive());
            entry.setWinner(player.getRole().camp() == camp);
            entries.add(entry);
        }
        settlement.setEntries(entries);
        s.setSettlement(settlement);
        s.setFinished(true);
        s.setDeadline(0);
        s.setCurrentSeat(null);
        s.getLogs().add(nextLog(s, -1, "对局结束:" + camp.getDisplayName() + "获胜(" + reason + ")"));
        audits.add(new WerewolfAudit(-1, AUDIT_SETTLE,
                detail(Map.of("camp", camp.name(), "reason", reason)), false));
    }

    /** 天亮/放逐死亡里第一个可以开枪的猎人(被毒杀不能开枪) */
    private static Integer firstShootableHunter(WerewolfGameState s, List<Integer> deaths,
            Map<String, Object> causes)
    {
        for (int seat : deaths)
        {
            WerewolfPlayerState player = s.player(seat);
            if (player.getRole() == WerewolfRole.HUNTER
                    && !CAUSE_POISON.equals(causes.get(String.valueOf(seat))))
            {
                return seat;
            }
        }
        return null;
    }

    // ---------------------------------------------------------------- 工具

    private static List<WerewolfRole> buildDeck(WerewolfRuleConfig rule)
    {
        List<WerewolfRole> deck = new ArrayList<>();
        for (int i = 0; i < rule.getWolfCount(); i++)
        {
            deck.add(WerewolfRole.WEREWOLF);
        }
        deck.addAll(rule.godRoles());
        for (int i = 0; i < rule.villagerCount(); i++)
        {
            deck.add(WerewolfRole.VILLAGER);
        }
        return deck;
    }

    private static List<String> godNames(WerewolfRuleConfig rule)
    {
        List<String> names = new ArrayList<>();
        for (WerewolfRole role : rule.godRoles())
        {
            names.add(role.getDisplayName());
        }
        return names;
    }

    private static void requireSeat(WerewolfGameState s, int seat)
    {
        if (seat < 0 || seat >= s.playerCount())
        {
            throw new ServiceException("座位不合法");
        }
    }

    private static void requireAliveTarget(WerewolfGameState s, int target)
    {
        requireSeat(s, target);
        if (!s.player(target).isAlive())
        {
            throw new ServiceException("目标玩家已经出局");
        }
    }

    private static List<Integer> aliveExcludeWolves(WerewolfGameState s)
    {
        List<Integer> targets = new ArrayList<>();
        for (int seat : s.getAliveSeats())
        {
            if (!s.player(seat).isWolf())
            {
                targets.add(seat);
            }
        }
        return targets;
    }

    private static List<Integer> aliveExclude(WerewolfGameState s, int seat)
    {
        List<Integer> targets = new ArrayList<>();
        for (int candidate : s.getAliveSeats())
        {
            if (candidate != seat)
            {
                targets.add(candidate);
            }
        }
        return targets;
    }

    private static void markDeath(WerewolfGameState s, int seat, String cause)
    {
        WerewolfPlayerState player = s.player(seat);
        player.setAlive(false);
        player.setDeathDay(s.getDayNo());
        player.setDeathCause(cause);
    }

    private static void publicLog(WerewolfGameState s, int seat, String text)
    {
        s.getLogs().add(nextLog(s, seat, text));
        while (s.getLogs().size() > LOG_LIMIT)
        {
            s.getLogs().remove(0);
        }
    }

    private static WerewolfLog nextLog(WerewolfGameState s, int seat, String text)
    {
        WerewolfLog row = new WerewolfLog(s.getLogSeq() + 1, seat, text);
        s.setLogSeq(s.getLogSeq() + 1);
        return row;
    }

    private static long nowPlus(Integer seconds)
    {
        int safe = seconds == null ? 25 : Math.max(5, seconds);
        return System.currentTimeMillis() + safe * 1000L;
    }

    private static List<Integer> single(Integer seat)
    {
        return seat == null ? List.of() : List.of(seat);
    }

    private static List<WerewolfActionType> witchActions(WerewolfGameState s, int seat)
    {
        Integer witchSeat = s.getAliveSeatOfRole(WerewolfRole.WITCH);
        if (!Integer.valueOf(seat).equals(witchSeat))
        {
            return List.of();
        }
        List<WerewolfActionType> actions = new ArrayList<>();
        WerewolfPlayerState player = s.player(seat);
        if (!player.isWitchSaveUsed() && s.getNightVictim() != null)
        {
            boolean selfBlocked = !Boolean.TRUE.equals(s.getRule().getWitchSelfSave())
                    && s.getNightVictim() == seat;
            if (!selfBlocked)
            {
                actions.add(WerewolfActionType.WITCH_SAVE);
            }
        }
        if (!player.isWitchPoisonUsed())
        {
            actions.add(WerewolfActionType.WITCH_POISON);
        }
        actions.add(WerewolfActionType.WITCH_SKIP);
        return actions;
    }

    private static List<Integer> witchTargets(WerewolfGameState s, int seat)
    {
        Integer witchSeat = s.getAliveSeatOfRole(WerewolfRole.WITCH);
        if (!Integer.valueOf(seat).equals(witchSeat))
        {
            return List.of();
        }
        WerewolfPlayerState player = s.player(seat);
        List<Integer> targets = new ArrayList<>();
        if (!player.isWitchPoisonUsed())
        {
            targets.addAll(aliveExclude(s, seat));
        }
        return targets;
    }

    private static String clipText(String text)
    {
        if (text == null)
        {
            return "";
        }
        String trimmed = text.trim();
        return trimmed.length() > TEXT_MAX ? trimmed.substring(0, TEXT_MAX) : trimmed;
    }

    /** 审计行 detail 序列化(失败降级为空对象,不影响动作路径) */
    private static String detail(Map<String, Object> payload)
    {
        try
        {
            return DETAIL_JSON.writeValueAsString(payload);
        }
        catch (Exception exception)
        {
            return "{}";
        }
    }
}
