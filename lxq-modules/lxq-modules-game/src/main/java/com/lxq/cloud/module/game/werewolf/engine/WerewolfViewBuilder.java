package com.lxq.cloud.module.game.werewolf.engine;

import com.lxq.cloud.module.game.werewolf.enums.WerewolfCamp;
import com.lxq.cloud.module.game.werewolf.enums.WerewolfActionType;
import com.lxq.cloud.module.game.werewolf.enums.WerewolfPhase;
import com.lxq.cloud.module.game.werewolf.enums.WerewolfRole;
import com.lxq.cloud.module.game.vo.WerewolfOptionsVO;
import com.lxq.cloud.module.game.vo.WerewolfOverVO;
import com.lxq.cloud.module.game.vo.WerewolfSeatVO;
import com.lxq.cloud.module.game.vo.WerewolfStateVO;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 狼人杀按人脱敏视图构建（纯静态；viewerSeat&lt;0 为观战/非成员视角）。
 *
 * <p>脱敏红线（服务端按人视角裁剪规则）：
 * ① 他人 role 恒 null——狼人同伴互见、终局全员亮牌是仅有的两个例外；
 * ② 夜晚行动阶段 currentSeat 只对行动者本人透出（天黑请闭眼），SPEECH/VOTE/SHOT 公开；
 * ③ 投票内容进行中不公开，只给已表态人数；
 * ④ 公开日志只含白天公告与公开发言，任何夜晚行动不进日志。
 *
 * @author lxq
 */
@Slf4j
public final class WerewolfViewBuilder
{
    /** 机器人名（服务层补位时使用；与 nms/mahjong 同风格） */
    private static final String[] BOT_NAMES = {
            "AI·月黑", "AI·风高", "AI·夜枭", "AI·乌鸦", "AI·守夜", "AI·雾隐",
            "AI·烛火", "AI·白鸦", "AI·灰狼", "AI·霜叶", "AI·远山", "AI·薄雾"
    };

    private static final int LOG_TAIL = 80;
    /** 与服务层 TYPE_CODE 保持一致（werewolf） */
    private static final String TYPE_CODE = "werewolf";

    private WerewolfViewBuilder()
    {
    }

    public static String botName(int seat)
    {
        return BOT_NAMES[Math.floorMod(seat, BOT_NAMES.length)];
    }

    /**
     * 组装 viewerSeat 视角的完整快照（主帧与 REST 详情共用；服务层负责装配 seatBases 身份信息）。
     *
     * @param seatBases 座位身份信息（按 seatNo 排序；等待期/开局后都由服务层从座位表装配）
     * @param ownerId   房主用户 id（前端展示房主徽标）
     */
    public static WerewolfStateVO forState(Long roomId, String roomNo, String status,
            WerewolfGameState s, List<WerewolfSeatVO> seatBases, int viewerSeat, Long ownerId)
    {
        WerewolfStateVO vo = new WerewolfStateVO();
        vo.setRoomId(roomId);
        vo.setRoomNo(roomNo);
        vo.setGameType(TYPE_CODE);
        vo.setStatus(status);
        vo.setRule(s.getRule());
        vo.setRuleSummary(s.getRule().summary());
        vo.setDayNo(s.getDayNo());
        vo.setOwnerId(ownerId);
        vo.setAliveCount(s.getAliveSeats().size());
        if (s.isFinished())
        {
            vo.setPhase(null);
            vo.setPhaseName(null);
            vo.setCurrentSeat(null);
            vo.setDeadline(0L);
        }
        else
        {
            vo.setPhase(s.getPhase().name());
            vo.setPhaseName(phaseName(s, viewerSeat));
            vo.setCurrentSeat(publicCurrentSeat(s, viewerSeat));
            vo.setDeadline(s.getDeadline());
        }
        vo.setServerTime(System.currentTimeMillis());
        vo.setVersion(s.getVersion());

        boolean viewerWolf = viewerSeat >= 0 && viewerSeat < s.playerCount()
                && s.player(viewerSeat).isWolf();
        boolean viewerWitch = viewerSeat >= 0 && viewerSeat < s.playerCount()
                && s.player(viewerSeat).getRole() == WerewolfRole.WITCH;
        boolean viewerSeer = viewerSeat >= 0 && viewerSeat < s.playerCount()
                && s.player(viewerSeat).getRole() == WerewolfRole.SEER;
        boolean viewerGuard = viewerSeat >= 0 && viewerSeat < s.playerCount()
                && s.player(viewerSeat).getRole() == WerewolfRole.GUARD;

        List<WerewolfSeatVO> seats = new ArrayList<>();
        for (WerewolfSeatVO base : seatBases)
        {
            WerewolfSeatVO seatView = buildSeatView(s, base, viewerSeat,
                    viewerWolf, s.isFinished());
            seats.add(seatView);
        }
        vo.setSeats(seats);

        if (viewerSeat >= 0 && viewerSeat < s.playerCount())
        {
            WerewolfRole myRole = s.player(viewerSeat).getRole();
            vo.setMySeat(viewerSeat);
            vo.setMyRole(myRole.name());
            vo.setMyCamp(myRole.camp().name());
            vo.setMyOptions(buildOptions(s, viewerSeat, viewerWitch, viewerSeer, viewerGuard));
        }
        else
        {
            vo.setMySeat(-1);
        }

        if (s.getPhase() == WerewolfPhase.SPEECH)
        {
            vo.setSpeechOrder(new ArrayList<>(s.getSpeechOrder()));
            vo.setSpokenSeats(new ArrayList<>(s.getSpokenSeats()));
        }
        if (s.getPhase() == WerewolfPhase.VOTE)
        {
            vo.setVoteCommitted(s.getVotes().size());
        }
        int logFrom = Math.max(0, s.getLogs().size() - LOG_TAIL);
        vo.setLogs(new ArrayList<>(s.getLogs().subList(logFrom, s.getLogs().size())));
        if (s.isFinished() && s.getSettlement() != null)
        {
            vo.setOver(overVo(roomId, roomNo, s));
        }
        return vo;
    }

    /** 单座位视图：身份按红线脱敏（本人/狼人同伴/终局例外） */
    private static WerewolfSeatVO buildSeatView(WerewolfGameState s, WerewolfSeatVO base,
            int viewerSeat, boolean viewerWolf, boolean finished)
    {
        // 广播复用同一组基础座位。每份个人视图只复制公开字段，避免串用上一位接收者的身份信息。
        WerewolfSeatVO seat = new WerewolfSeatVO();
        seat.setRoomId(base.getRoomId());
        seat.setSeatNo(base.getSeatNo());
        seat.setUserId(base.getUserId());
        seat.setUserName(base.getUserName());
        seat.setNickName(base.getNickName());
        seat.setAvatar(base.getAvatar());
        seat.setIsBot(base.getIsBot());
        seat.setReady(base.getReady());
        seat.setRematch(base.getRematch());
        WerewolfPlayerState player = s.player(base.getSeatNo());
        seat.setAlive(player.isAlive());
        seat.setDeathDay(player.getDeathDay());
        if (finished || base.getSeatNo() == viewerSeat || (viewerWolf && player.isWolf()))
        {
            seat.setRole(player.getRole().name());
            seat.setRoleLabel(player.getRole().getDisplayName());
        }
        if (finished)
        {
            seat.setIsWinner(base.getIsWinner());
            seat.setDeathCause(player.getDeathCause());
        }
        return seat;
    }

    /** 我的可用行动（引擎合法动作 + 角色专属信息按需透出） */
    /** 狼人视角:夜晚狼频道私聊（仅狼人可见,入 myOptions.wolfChats） */
    private static void applyWolfChats(WerewolfGameState s, int viewerSeat,
            WerewolfOptionsVO options)
    {
        if (viewerSeat < 0 || viewerSeat >= s.playerCount() || !s.player(viewerSeat).isWolf())
        {
            return;
        }
        options.setWolfChats(new ArrayList<>(s.getWolfChats()));
    }
    private static WerewolfOptionsVO buildOptions(WerewolfGameState s, int viewerSeat,
            boolean viewerWitch, boolean viewerSeer, boolean viewerGuard)
    {
        WerewolfOptionsVO options = new WerewolfOptionsVO();
        List<WerewolfActionType> legal = WerewolfEngine.legalActions(s, viewerSeat);
        options.setCanAct(!legal.isEmpty());
        for (WerewolfActionType type : legal)
        {
            options.getActions().add(type.name());
        }
        options.setTargets(WerewolfEngine.legalTargets(s, viewerSeat));
        if (viewerWitch)
        {
            WerewolfPlayerState witch = s.player(viewerSeat);
            options.setWitchSaveUsed(witch.isWitchSaveUsed());
            options.setWitchPoisonUsed(witch.isWitchPoisonUsed());
            if (s.getPhase() == WerewolfPhase.WITCH)
            {
                options.setWitchKnownVictim(s.getNightVictim());
            }
        }
        if (viewerGuard)
        {
            options.setGuardBlockedSeat(s.player(viewerSeat).getLastGuardedSeat());
        }
        if (viewerSeer)
        {
            options.setSeerChecks(new LinkedHashMap<>(s.getSeerChecks()));
        }
        if (s.player(viewerSeat).isWolf())
        {
            List<Integer> mates = new ArrayList<>();
            for (int mate : s.getAliveWolfSeats())
            {
                if (mate != viewerSeat)
                {
                    mates.add(mate);
                }
            }
            options.setWolfMates(mates);
            applyWolfChats(s, viewerSeat, options);
        }
        if (s.getPhase() == WerewolfPhase.VOTE)
        {
            options.setVoted(s.getVotes().containsKey(viewerSeat));
        }
        return options;
    }

    /** 阶段文案：夜晚行动步骤只对行动者本人明示,他人只见"天黑请闭眼" */
    private static String phaseName(WerewolfGameState s, int viewerSeat)
    {
        return switch (s.getPhase())
        {
            case GUARD -> viewerSeat != -1 && viewerSeat == s.getAliveSeatOfRole(WerewolfRole.GUARD)
                    ? "夜晚·守卫行动"
                    : "夜晚·天黑请闭眼";
            case WOLF -> viewerSeat != -1 && s.player(viewerSeat).isWolf()
                    ? "夜晚·狼人行动"
                    : "夜晚·天黑请闭眼";
            case SEER -> viewerSeat != -1 && viewerSeat == s.getAliveSeatOfRole(WerewolfRole.SEER)
                    ? "夜晚·预言家查验"
                    : "夜晚·天黑请闭眼";
            case WITCH -> viewerSeat != -1 && viewerSeat == s.getAliveSeatOfRole(WerewolfRole.WITCH)
                    ? "夜晚·女巫用药"
                    : "夜晚·天黑请闭眼";
            case SPEECH -> "白天·依次发言";
            case VOTE -> "白天·投票放逐";
            case SHOT -> "猎人开枪";
        };
    }

    /** 公开 currentSeat 策略:发言/开枪公开;夜晚行动只给行动者本人;投票期多人同动为 null */
    private static Integer publicCurrentSeat(WerewolfGameState s, int viewerSeat)
    {
        return switch (s.getPhase())
        {
            case SPEECH, SHOT -> s.getCurrentSeat();
            case GUARD, SEER, WITCH -> viewerSeat != -1 && Integer.valueOf(viewerSeat).equals(s.getCurrentSeat())
                    ? s.getCurrentSeat()
                    : null;
            case WOLF -> viewerSeat != -1 && s.player(viewerSeat).isWolf() ? s.getCurrentSeat() : null;
            case VOTE -> null;
        };
    }

    /** 终局明细（全员亮牌,来自结算固化数据） */
    public static WerewolfOverVO overVo(Long roomId, String roomNo, WerewolfGameState s)
    {
        WerewolfOverVO over = new WerewolfOverVO();
        over.setRoomId(roomId);
        over.setRoomNo(roomNo);
        WerewolfSettlement settlement = s.getSettlement();
        if (settlement == null)
        {
            return over;
        }
        over.setWinnerCamp(settlement.getWinnerCamp().name());
        over.setWinnerCampLabel(campLabel(settlement.getWinnerCamp()));
        over.setReason(settlement.getReason());
        over.setDayNo(s.getDayNo());
        over.setEntries(settlement.getEntries());
        return over;
    }

    private static String campLabel(WerewolfCamp camp)
    {
        return camp == WerewolfCamp.WOLF ? "狼人阵营" : "好人阵营";
    }

    /** role 枚举名 → 中文名（服务层时间线/VO 装配用） */
    public static String roleLabel(WerewolfRole role)
    {
        return role == null ? "" : role.getDisplayName();
    }

    /** 审计动作名 → 中文名（服务层时间线用） */
    public static String actionLabel(String action)
    {
        return switch (action)
        {
            case "START" -> "开局";
            case "GUARD" -> "守卫守护";
            case "WOLF_KILL" -> "狼人袭击";
            case "WOLF_CHAT" -> "狼频道";
            case "SEER" -> "预言家查验";
            case "WITCH_SAVE" -> "女巫·解药";
            case "WITCH_POISON" -> "女巫·毒药";
            case "WITCH_SKIP" -> "女巫·不用药";
            case "DAWN" -> "天亮";
            case "SPEECH" -> "发言";
            case "VOTE" -> "投票";
            case "EXILE" -> "放逐出局";
            case "EXILE_TIE" -> "平票";
            case "HUNT" -> "猎人开枪";
            case "SETTLE" -> "结算";
            default -> action;
        };
    }
}
