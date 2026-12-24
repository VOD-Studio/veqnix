package com.lxq.cloud.module.game.mahjong.engine;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.lxq.cloud.module.game.mahjong.enums.MahjongActionType;
import com.lxq.cloud.module.game.mahjong.enums.MahjongMeldKind;
import com.lxq.cloud.module.game.mahjong.enums.MahjongPhase;
import com.lxq.cloud.module.game.vo.MahjongOptionsVO;
import com.lxq.cloud.module.game.vo.MahjongTingVO;
import com.lxq.common.core.exception.ServiceException;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * 红中麻将引擎（内存权威；纯规则，不含持久化与推送）。
 *
 * <p>流程：开局发 13 张 → 庄家（0 号位）自动摸牌进入 DRAWN（可 胡/暗杠·补杠/出牌）→ 出牌后按规则开启 CLAIM。
 * 应答优先级为胡、杠、碰、吃，同级按座次。全部过则下家摸牌，胡牌或流局进入 FINISHED。
 *
 * <p>服务端权威：洗牌/发牌/摸牌/胡牌/碰杠判定全部在此完成；客户端只发意图（{@link MahjongAction}），
 * 任何非法动作抛 {@link ServiceException}（红中不可打出/碰杠、非本人回合、手里没有的牌、未听牌胡牌等）。
 *
 * <p>审计：每条动作路径返回 {@link MahjongAudit} 列表由服务层落库；DRAW/HU/SETTLE 行含隐藏信息，
 * 门户时间线进行中脱敏，仅后台审计与终局可见。公开日志（logs）不含摸牌内容。
 *
 * @author lxq
 */
public class MahjongEngine
{
    public static final int PLAYERS = 4;

    public static final String AUDIT_START = "START";

    public static final String AUDIT_DRAW = "DRAW";

    public static final String AUDIT_DISCARD = "DISCARD";

    public static final String AUDIT_CHI = "CHI";

    public static final String AUDIT_PENG = "PENG";

    public static final String AUDIT_GANG = "GANG";

    public static final String AUDIT_PASS = "PASS";

    public static final String AUDIT_HU = "HU";

    public static final String AUDIT_DRAW_GAME = "DRAW_GAME";

    public static final String AUDIT_SETTLE = "SETTLE";

    private static final int LOG_LIMIT = 200;

    private static final ObjectMapper JSON = new ObjectMapper();

    private static final String[] BOT_WINDS = {"东风", "南风", "西风", "北风"};

    private final long actionTimeoutSeconds;

    public MahjongEngine(long actionTimeoutSeconds)
    {
        this.actionTimeoutSeconds = Math.max(5, actionTimeoutSeconds);
    }

    /** 开局座位入参 */
    public record MahjongSeatInit(long userId, boolean bot, String nickName)
    {
    }

    /** 开局结果（引擎态 + 开局审计行） */
    public record MahjongStart(MahjongGameState state, List<MahjongAudit> audits)
    {
    }

    // ==================== 开局 ====================

    /** 开局：按规则构池洗牌、每人发 13 张、庄家（0 号位）摸牌进 DRAWN */
    public MahjongStart newGame(long roomId, List<MahjongSeatInit> seats, MahjongRuleConfig rule, Random random)
    {
        if (seats == null || seats.size() != PLAYERS)
        {
            throw new ServiceException("红中麻将需要 4 名玩家");
        }
        MahjongRuleConfig normalized = (rule == null ? MahjongRuleConfig.defaults() : rule).normalize();
        MahjongGameState s = new MahjongGameState();
        s.setRoomId(roomId);
        s.setRule(normalized);
        s.setRandom(random == null ? new SecureRandom() : random);
        for (int seat = 0; seat < PLAYERS; seat++)
        {
            MahjongSeatInit init = seats.get(seat);
            MahjongPlayerState p = new MahjongPlayerState();
            p.setSeatNo(seat);
            p.setUserId(init.userId());
            p.setBot(init.bot());
            p.setNickName(init.nickName() == null || init.nickName().isBlank()
                    ? displayName(null, seat, init.bot()) : init.nickName());
            s.getPlayers().add(p);
        }
        List<String> pool = MahjongTiles.buildPool(normalized.isIncludeHonors());
        Collections.shuffle(pool, s.getRandom());
        for (int round = 0; round < 13; round++)
        {
            for (int seat = 0; seat < PLAYERS; seat++)
            {
                s.player(seat).getHand().add(pool.remove(0));
            }
        }
        s.setWall(pool);
        for (MahjongPlayerState p : s.getPlayers())
        {
            MahjongTiles.sort(p.getHand());
        }
        List<MahjongAudit> audits = new ArrayList<>();
        ObjectNode start = JSON.createObjectNode();
        start.put("pool", normalized.poolSize());
        start.put("wall", pool.size());
        start.put("dealer", 0);
        start.put("honors", normalized.isIncludeHonors());
        audits.add(new MahjongAudit(-1, AUDIT_START, start.toString(), false));
        log(s, -1, "对局开始：牌池 " + normalized.poolSize() + " 张，牌墙 " + pool.size() + " 张，"
                + displayName(s, 0) + " 先摸牌");
        draw(s, 0, false, audits);
        return new MahjongStart(s, audits);
    }

    // ==================== 动作入口 ====================

    /** 玩家/机器人动作（锁内调用；非法动作抛 ServiceException，调用方须丢弃缓存态） */
    public List<MahjongAudit> act(MahjongGameState s, int seat, MahjongAction action)
    {
        if (s == null || s.isFinished())
        {
            throw new ServiceException("对局已结束");
        }
        if (action == null || action.type() == null)
        {
            throw new ServiceException("缺少动作类型");
        }
        MahjongPlayerState p = requireSeat(s, seat);
        List<MahjongAudit> audits = new ArrayList<>();
        if (MahjongTiles.isWild(action.tile()))
        {
            switch (action.type())
            {
                case DISCARD -> throw new ServiceException("红中是赖子，不能打出");
                case PENG -> throw new ServiceException("红中是赖子，不能碰");
                case GANG -> throw new ServiceException("红中是赖子，不能杠");
                default -> { }
            }
        }
        if (s.getClaim() != null && action.tile() != null
                && (action.type() == MahjongActionType.PENG || action.type() == MahjongActionType.GANG)
                && !action.tile().equals(s.getClaim().getTile()))
        {
            throw new ServiceException("碰杠的牌与当前出牌不符");
        }
        switch (action.type())
        {
            case DISCARD -> discard(s, p, action.tile(), false, audits);
            case HU ->
            {
                if (s.getPhase() == MahjongPhase.CLAIM)
                {
                    respond(s, p, MahjongClaim.RESPOND_HU, false, audits);
                }
                else
                {
                    hu(s, p, false, audits);
                }
            }
            case GANG ->
            {
                if (s.getPhase() == MahjongPhase.DRAWN)
                {
                    gangOnTurn(s, p, action, false, audits);
                }
                else if (s.getPhase() == MahjongPhase.CLAIM)
                {
                    respond(s, p, MahjongClaim.RESPOND_GANG, false, audits);
                }
                else
                {
                    throw new ServiceException("当前不能杠");
                }
            }
            case CHI ->
            {
                if (!s.getRule().isEnableChi())
                {
                    throw new ServiceException("本房间不允许吃牌");
                }
                if (action.tile() == null || s.getClaim() == null || !chiStarts(s, seat).contains(action.tile()))
                {
                    throw new ServiceException("只能用手中的数牌吃上家的牌，请选择合法顺子");
                }
                if (s.getClaim().getResponses().containsKey(seat))
                {
                    throw new ServiceException("你已表态");
                }
                s.getClaim().setChiStart(action.tile());
                respond(s, p, MahjongClaim.RESPOND_CHI, false, audits);
            }
            case PENG -> respond(s, p, MahjongClaim.RESPOND_PENG, false, audits);
            case PASS -> respond(s, p, MahjongClaim.RESPOND_PASS, false, audits);
            default -> throw new ServiceException("不支持的动作");
        }
        return audits;
    }

    /** 超时默认处理：DRAWN=系统代打一张最无用的牌；CLAIM=未表态者一律过（调用方负责判定是否已超时） */
    public List<MahjongAudit> onTimeout(MahjongGameState s)
    {
        List<MahjongAudit> audits = new ArrayList<>();
        if (s == null || s.isFinished())
        {
            return audits;
        }
        if (s.getPhase() == MahjongPhase.DRAWN)
        {
            MahjongPlayerState player = s.player(s.getTurnSeat());
            if (player.getHand().stream().allMatch(MahjongTiles::isWild))
            {
                // 四副露后摸到第二张红中，只能自摸，不能代打红中。
                hu(s, player, true, audits);
            }
            else
            {
                discard(s, player, MahjongBotBrain.pickDiscard(s, s.getTurnSeat()), true, audits);
            }
        }
        else if (s.getPhase() == MahjongPhase.CLAIM && s.getClaim() != null)
        {
            MahjongClaim claim = s.getClaim();
            for (Integer seat : new ArrayList<>(claim.getPending()))
            {
                if (s.getClaim() == null)
                {
                    break;
                }
                if (!claim.getResponses().containsKey(seat))
                {
                    respond(s, s.player(seat), MahjongClaim.RESPOND_PASS, true, audits);
                }
            }
        }
        return audits;
    }

    // ==================== 查询（服务层/视图/机器人共用） ====================

    /** 当前首个待动作座位（DRAWN=turnSeat；CLAIM=首个未表态者；终局=null）。独立 if 赋值避免拆箱陷阱 */
    public static Integer pendingSeat(MahjongGameState s)
    {
        if (s == null || s.isFinished())
        {
            return null;
        }
        if (s.getPhase() == MahjongPhase.DRAWN)
        {
            return s.getTurnSeat();
        }
        if (s.getPhase() == MahjongPhase.CLAIM && s.getClaim() != null)
        {
            for (Integer seat : s.getClaim().getPending())
            {
                if (!s.getClaim().getResponses().containsKey(seat))
                {
                    return seat;
                }
            }
        }
        return null;
    }

    /** 当前全部待动作座位（CLAIM 期可能多个） */
    public static List<Integer> pendingSeats(MahjongGameState s)
    {
        List<Integer> result = new ArrayList<>();
        Integer seat = pendingSeat(s);
        if (seat == null)
        {
            return result;
        }
        if (s.getPhase() == MahjongPhase.CLAIM)
        {
            for (Integer pending : s.getClaim().getPending())
            {
                if (!s.getClaim().getResponses().containsKey(pending))
                {
                    result.add(pending);
                }
            }
        }
        else
        {
            result.add(seat);
        }
        return result;
    }

    private static boolean canDiscardHu(MahjongGameState s, int seat)
    {
        MahjongRuleConfig rule = s.getRule();
        MahjongPlayerState player = s.player(seat);
        if (rule.isOnlySelfDraw() || seat == s.getLastDiscardSeat()
                || (!rule.isAllowDiscardHuWithZhong() && player.getHand().contains(MahjongTiles.ZHONG)))
        {
            return false;
        }
        List<String> hand = new ArrayList<>(player.getHand());
        hand.add(s.getLastDiscard().getTile());
        return MahjongHandParser.canHu(hand, player.getMelds(), s.wildTile());
    }

    /** 吃碰要用掉两张非红中牌，之后必须还有合法弃牌。 */
    private static boolean canDiscardAfterClaim(List<String> hand)
    {
        return hand.size() - MahjongTiles.count(hand, MahjongTiles.ZHONG) > 2;
    }

    private static List<String> chiStarts(MahjongGameState s, int seat)
    {
        List<String> starts = new ArrayList<>();
        if (!s.getRule().isEnableChi() || seat != (s.getLastDiscardSeat() + 1) % PLAYERS)
        {
            return starts;
        }
        String tile = s.getLastDiscard().getTile();
        if (!MahjongTiles.isSuit(tile) || !canDiscardAfterClaim(s.player(seat).getHand()))
        {
            return starts;
        }
        int index = MahjongTiles.indexOf(tile);
        int suit = index / 9 * 9;
        List<String> hand = s.player(seat).getHand();
        for (int start = Math.max(suit, index - 2); start <= Math.min(index, suit + 6); start++)
        {
            if (IntStream.range(start, start + 3).allMatch(i -> i == index || hand.contains(MahjongTiles.codeAt(i))))
            {
                starts.add(MahjongTiles.codeAt(start));
            }
        }
        return starts;
    }

    public static boolean canPeng(MahjongGameState s, int seat)
    {
        if (s == null || s.getPhase() != MahjongPhase.CLAIM || s.getClaim() == null || isWildTile(s, s.getClaim().getTile()))
        {
            return false;
        }
        return s.getClaim().getPending().contains(seat)
                && canDiscardAfterClaim(s.player(seat).getHand())
                && MahjongTiles.count(s.player(seat).getHand(), s.getClaim().getTile()) >= 2;
    }

    public static boolean canMingGang(MahjongGameState s, int seat)
    {
        if (s == null || s.getPhase() != MahjongPhase.CLAIM || s.getClaim() == null || isWildTile(s, s.getClaim().getTile()))
        {
            return false;
        }
        return s.getClaim().getPending().contains(seat)
                && MahjongTiles.count(s.player(seat).getHand(), s.getClaim().getTile()) >= 3;
    }

    /** 某座位当前合法动作与听牌提示（前端展示用；服务端对每个动作仍全量校验） */
    public static MahjongOptionsVO options(MahjongGameState s, int seat)
    {
        MahjongOptionsVO o = new MahjongOptionsVO();
        if (s == null || s.isFinished() || seat < 0 || seat >= PLAYERS)
        {
            return o;
        }
        MahjongPlayerState p = s.player(seat);
        MahjongRuleConfig rule = s.getRule();
        String wild = s.wildTile();
        if (s.getPhase() == MahjongPhase.DRAWN && seat == s.getTurnSeat())
        {
            o.setMyTurn(true);
            if (s.getDrawnTile() != null)
            {
                o.setCanHu(MahjongHandParser.canHu(p.getHand(), p.getMelds(), wild));
            }
            for (String tile : MahjongTiles.distinctSorted(p.getHand()))
            {
                if (MahjongTiles.isWild(tile))
                {
                    continue;
                }
                if (MahjongTiles.count(p.getHand(), tile) == 4)
                {
                    o.getAnGang().add(tile);
                }
                else if (hasPeng(p, tile))
                {
                    o.getBuGang().add(tile);
                }
            }
            for (String tile : MahjongTiles.distinctSorted(p.getHand()))
            {
                if (MahjongTiles.isWild(tile))
                {
                    continue;
                }
                o.getLegalDiscards().add(tile);
            }
            o.setMustDiscard(!o.getLegalDiscards().isEmpty());
            // 听牌提示：打出某张后所听之牌（仅本人视角下发）
            for (String tile : o.getLegalDiscards())
            {
                List<String> rest = new ArrayList<>(p.getHand());
                rest.remove(tile);
                List<String> waits = MahjongHandParser.waits(rest, p.getMelds(), rule);
                if (!waits.isEmpty())
                {
                    o.getTing().add(new MahjongTingVO(tile, waits));
                }
            }
        }
        else if (s.getPhase() == MahjongPhase.CLAIM && s.getClaim() != null
                && s.getClaim().getPending().contains(seat) && !s.getClaim().getResponses().containsKey(seat))
        {
            o.setMyTurn(true);
            o.setCanPass(true);
            o.setCanHu(canDiscardHu(s, seat));
            o.setChiStarts(chiStarts(s, seat));
            o.setCanPeng(canPeng(s, seat));
            o.setCanMingGang(canMingGang(s, seat));
        }
        return o;
    }

    /** 展示名（昵称缺失回退：机器人 AI·风向，真人 玩家N） */
    public static String displayName(MahjongGameState s, int seat)
    {
        if (s == null || seat < 0 || seat >= s.getPlayers().size())
        {
            return "系统";
        }
        MahjongPlayerState p = s.player(seat);
        return displayName(p.getNickName(), seat, p.isBot());
    }

    public static String displayName(String nickName, int seat, boolean bot)
    {
        if (nickName != null && !nickName.isBlank())
        {
            return nickName;
        }
        return bot ? "AI·" + BOT_WINDS[Math.floorMod(seat, PLAYERS)] : "玩家" + (seat + 1);
    }

    // ==================== 动作实现 ====================

    private void discard(MahjongGameState s, MahjongPlayerState p, String tile, boolean auto, List<MahjongAudit> audits)
    {
        if (s.getPhase() != MahjongPhase.DRAWN)
        {
            throw new ServiceException("现在不是出牌时机");
        }
        if (p.getSeatNo() != s.getTurnSeat())
        {
            throw new ServiceException("还没轮到你出牌");
        }
        if (tile == null)
        {
            throw new ServiceException("请选择要打出的牌");
        }
        if (!p.getHand().contains(tile))
        {
            throw new ServiceException("你手里没有这张牌");
        }
        if (MahjongTiles.isWild(tile))
        {
            throw new ServiceException("红中是赖子，不能打出");
        }
        boolean tsumogiri = tile.equals(s.getDrawnTile());
        p.getHand().remove(tile);
        MahjongDiscard discard = new MahjongDiscard(tile, false, tsumogiri);
        p.getDiscards().add(discard);
        s.setLastDiscard(discard);
        s.setLastDiscardSeat(p.getSeatNo());
        s.setDrawnTile(null);
        s.setAfterKong(false);
        ObjectNode node = JSON.createObjectNode();
        node.put("tile", tile);
        node.put("tsumogiri", tsumogiri);
        node.put("wall", s.getWall().size());
        audits.add(new MahjongAudit(p.getSeatNo(), AUDIT_DISCARD, node.toString(), auto));
        log(s, p.getSeatNo(), displayName(s, p.getSeatNo()) + " 打出 " + MahjongTiles.label(tile));
        openClaim(s, audits);
    }

    /** 仅允许有合法响应的座位表态，无人响应即下家摸牌 */
    private void openClaim(MahjongGameState s, List<MahjongAudit> audits)
    {
        String tile = s.getLastDiscard().getTile();
        List<Integer> pending = new ArrayList<>();
        if (!MahjongTiles.isWild(tile))
        {
            for (int step = 1; step < PLAYERS; step++)
            {
                int seat = (s.getLastDiscardSeat() + step) % PLAYERS;
                List<String> hand = s.player(seat).getHand();
                if ((canDiscardAfterClaim(hand) && MahjongTiles.count(hand, tile) >= 2)
                        || !chiStarts(s, seat).isEmpty() || canDiscardHu(s, seat))
                {
                    pending.add(seat);
                }
            }
        }
        if (pending.isEmpty())
        {
            nextDraw(s, audits);
            return;
        }
        MahjongClaim claim = new MahjongClaim();
        claim.setDiscardSeat(s.getLastDiscardSeat());
        claim.setTile(tile);
        claim.setPending(pending);
        claim.setDeadline(deadline());
        s.setClaim(claim);
        s.setPhase(MahjongPhase.CLAIM);
        s.setDeadline(claim.getDeadline());
    }

    private void nextDraw(MahjongGameState s, List<MahjongAudit> audits)
    {
        draw(s, (s.getLastDiscardSeat() + 1) % PLAYERS, false, audits);
    }

    /** 摸牌：正常从 wall[0]，杠后补牌从末尾；牌墙空即流局 */
    private void draw(MahjongGameState s, int seat, boolean replacement, List<MahjongAudit> audits)
    {
        if (s.getWall().isEmpty())
        {
            finishDraw(s, audits);
            return;
        }
        String tile = replacement ? s.getWall().remove(s.getWall().size() - 1) : s.getWall().remove(0);
        MahjongPlayerState p = s.player(seat);
        p.getHand().add(tile);
        MahjongTiles.sort(p.getHand());
        s.setTurnSeat(seat);
        s.setTurnNo(s.getTurnNo() + 1);
        s.setPhase(MahjongPhase.DRAWN);
        s.setDrawnTile(tile);
        s.setAfterKong(replacement);
        s.setClaim(null);
        s.setDeadline(deadline());
        ObjectNode node = JSON.createObjectNode();
        node.put("tile", tile);
        node.put("replacement", replacement);
        node.put("wall", s.getWall().size());
        audits.add(new MahjongAudit(seat, AUDIT_DRAW, node.toString(), false));
        log(s, seat, displayName(s, seat) + (replacement ? " 杠后补牌" : " 摸了一张牌"));
    }

    /** CLAIM 期表态（HU/GANG/PENG/CHI/PASS）；全部表态即结算 */
    private void respond(MahjongGameState s, MahjongPlayerState p, String response, boolean auto, List<MahjongAudit> audits)
    {
        if (s.getPhase() != MahjongPhase.CLAIM || s.getClaim() == null)
        {
            throw new ServiceException("当前没有可响应的出牌");
        }
        MahjongClaim claim = s.getClaim();
        int seat = p.getSeatNo();
        if (!claim.getPending().contains(seat))
        {
            throw new ServiceException("你不能响应这张出牌");
        }
        if (claim.getResponses().containsKey(seat))
        {
            throw new ServiceException("你已表态");
        }
        switch (response)
        {
            case MahjongClaim.RESPOND_HU ->
            {
                if (!canDiscardHu(s, seat))
                {
                    throw new ServiceException("当前规则或牌型不允许点炮胡");
                }
            }
            case MahjongClaim.RESPOND_CHI -> { /* 起牌在 act 中校验并记录 */ }
            case MahjongClaim.RESPOND_PENG ->
            {
                if (!canPeng(s, seat))
                {
                    throw new ServiceException("不能碰这张牌");
                }
            }
            case MahjongClaim.RESPOND_GANG ->
            {
                if (!canMingGang(s, seat))
                {
                    throw new ServiceException("不能杠这张牌");
                }
            }
            case MahjongClaim.RESPOND_PASS ->
            {
                ObjectNode node = JSON.createObjectNode();
                node.put("tile", claim.getTile());
                audits.add(new MahjongAudit(seat, AUDIT_PASS, node.toString(), auto));
            }
        }
        claim.getResponses().put(seat, response);
        resolveClaim(s, audits);
    }

    /** 全部表态后结算：胡、杠、碰、吃依次优先，同级按离出牌者座位序；全过→下家摸牌 */
    private void resolveClaim(MahjongGameState s, List<MahjongAudit> audits)
    {
        MahjongClaim claim = s.getClaim();
        if (claim == null || !claim.resolved())
        {
            return;
        }
        Integer huSeat = firstResponded(claim, MahjongClaim.RESPOND_HU);
        Integer chiSeat = firstResponded(claim, MahjongClaim.RESPOND_CHI);
        Integer gangSeat = firstResponded(claim, MahjongClaim.RESPOND_GANG);
        Integer pengSeat = firstResponded(claim, MahjongClaim.RESPOND_PENG);
        s.setClaim(null);
        if (huSeat != null)
        {
            MahjongPlayerState winner = s.player(huSeat);
            markClaimed(s);
            winner.getHand().add(claim.getTile());
            MahjongTiles.sort(winner.getHand());
            finishWin(s, winner, claim.getDiscardSeat(), false, audits);
        }
        else if (gangSeat != null)
        {
            mingGang(s, s.player(gangSeat), claim, audits);
        }
        else if (pengSeat != null)
        {
            expose(s, s.player(pengSeat), claim, MahjongMeldKind.PENG, audits);
        }
        else if (chiSeat != null)
        {
            expose(s, s.player(chiSeat), claim, MahjongMeldKind.CHI, audits);
        }
        else
        {
            nextDraw(s, audits);
        }
    }

    private void expose(MahjongGameState s, MahjongPlayerState p, MahjongClaim claim, MahjongMeldKind kind,
            List<MahjongAudit> audits)
    {
        String tile = claim.getTile();
        if (kind == MahjongMeldKind.CHI)
        {
            tile = claim.getChiStart();
            int start = MahjongTiles.indexOf(tile);
            for (int i = start; i < start + 3; i++)
            {
                String code = MahjongTiles.codeAt(i);
                if (!code.equals(claim.getTile()))
                {
                    removeCopies(p.getHand(), code, 1);
                }
            }
        }
        else
        {
            removeCopies(p.getHand(), tile, 2);
        }
        p.getMelds().add(MahjongMeld.of(kind, tile, claim.getDiscardSeat()));
        markClaimed(s);
        s.setTurnSeat(p.getSeatNo());
        s.setPhase(MahjongPhase.DRAWN);
        s.setDrawnTile(null);
        s.setAfterKong(false);
        s.setDeadline(deadline());
        ObjectNode node = JSON.createObjectNode();
        node.put("tile", claim.getTile());
        node.put("from", claim.getDiscardSeat());
        node.put("meldTile", tile);
        audits.add(new MahjongAudit(p.getSeatNo(), kind.name(), node.toString(), false));
        log(s, p.getSeatNo(), displayName(s, p.getSeatNo()) + " " + kind.getLabel() + "了 " + MahjongTiles.label(claim.getTile()));
    }

    // 从 JSON 恢复后 lastDiscard 和牌河末张是两个对象。
    private static void markClaimed(MahjongGameState s)
    {
        s.getLastDiscard().setClaimed(true);
        List<MahjongDiscard> river = s.player(s.getLastDiscardSeat()).getDiscards();
        river.get(river.size() - 1).setClaimed(true);
    }

    private void mingGang(MahjongGameState s, MahjongPlayerState p, MahjongClaim claim, List<MahjongAudit> audits)
    {
        removeCopies(p.getHand(), claim.getTile(), 3);
        p.getMelds().add(MahjongMeld.of(MahjongMeldKind.MING_GANG, claim.getTile(), claim.getDiscardSeat()));
        markClaimed(s);
        ObjectNode node = JSON.createObjectNode();
        node.put("kind", MahjongMeldKind.MING_GANG.name());
        node.put("tile", claim.getTile());
        node.put("from", claim.getDiscardSeat());
        node.put("wall", s.getWall().size());
        audits.add(new MahjongAudit(p.getSeatNo(), AUDIT_GANG, node.toString(), false));
        log(s, p.getSeatNo(), displayName(s, p.getSeatNo()) + " 明杠 " + MahjongTiles.label(claim.getTile()));
        draw(s, p.getSeatNo(), true, audits);
    }

    /** DRAWN 期杠：暗杠（4 张在手）/补杠（已有碰 + 手握第 4 张）；杠后尾部补牌 */
    private void gangOnTurn(MahjongGameState s, MahjongPlayerState p, MahjongAction action, boolean auto,
            List<MahjongAudit> audits)
    {
        if (p.getSeatNo() != s.getTurnSeat())
        {
            throw new ServiceException("还没轮到你动作");
        }
        String tile = action.tile();
        if (tile == null)
        {
            throw new ServiceException("请选择要杠的牌");
        }
        if (!p.getHand().contains(tile))
        {
            throw new ServiceException("你手里没有这张牌");
        }
        MahjongMeldKind kind = action.gangKind();
        if (kind == MahjongMeldKind.MING_GANG)
        {
            throw new ServiceException("明杠只能在别人出牌后进行");
        }
        if (kind == null)
        {
            kind = MahjongTiles.count(p.getHand(), tile) == 4 ? MahjongMeldKind.AN_GANG : MahjongMeldKind.BU_GANG;
        }
        ObjectNode node = JSON.createObjectNode();
        node.put("kind", kind.name());
        node.put("tile", tile);
        node.put("wall", s.getWall().size());
        switch (kind)
        {
            case AN_GANG ->
            {
                if (MahjongTiles.count(p.getHand(), tile) != 4)
                {
                    throw new ServiceException("暗杠需要 4 张相同的牌");
                }
                removeCopies(p.getHand(), tile, 4);
                p.getMelds().add(MahjongMeld.of(MahjongMeldKind.AN_GANG, tile, null));
                audits.add(new MahjongAudit(p.getSeatNo(), AUDIT_GANG, node.toString(), auto));
                log(s, p.getSeatNo(), displayName(s, p.getSeatNo()) + " 暗杠 " + MahjongTiles.label(tile));
            }
            case BU_GANG ->
            {
                MahjongMeld peng = p.getMelds().stream()
                        .filter(meld -> meld.getKind() == MahjongMeldKind.PENG && tile.equals(meld.getTile()))
                        .findFirst().orElse(null);
                if (peng == null)
                {
                    throw new ServiceException("没有可补杠的碰");
                }
                removeCopies(p.getHand(), tile, 1);
                peng.setKind(MahjongMeldKind.BU_GANG);
                audits.add(new MahjongAudit(p.getSeatNo(), AUDIT_GANG, node.toString(), auto));
                log(s, p.getSeatNo(), displayName(s, p.getSeatNo()) + " 补杠 " + MahjongTiles.label(tile));
            }
            default -> throw new ServiceException("当前只能暗杠或补杠");
        }
        draw(s, p.getSeatNo(), true, audits);
    }

    /** 自摸胡：必须本回合有摸牌（碰后不可直接胡），牌型由引擎判定 */
    private void hu(MahjongGameState s, MahjongPlayerState p, boolean auto, List<MahjongAudit> audits)
    {
        if (s.getPhase() != MahjongPhase.DRAWN)
        {
            throw new ServiceException("现在不能胡牌");
        }
        if (p.getSeatNo() != s.getTurnSeat())
        {
            throw new ServiceException("还没轮到你动作");
        }
        if (s.getDrawnTile() == null)
        {
            throw new ServiceException("吃碰后没有摸牌，不能自摸");
        }
        if (!MahjongHandParser.canHu(p.getHand(), p.getMelds(), s.wildTile()))
        {
            throw new ServiceException("牌型不成立，不能胡牌");
        }
        finishWin(s, p, null, auto, audits);
    }

    // ==================== 终局 ====================

    private void finishWin(MahjongGameState s, MahjongPlayerState winner, Integer discarder,
            boolean auto, List<MahjongAudit> audits)
    {
        boolean afterKong = discarder == null && s.isAfterKong();
        boolean lastTile = discarder == null && s.getWall().isEmpty();
        MahjongRuleConfig rule = s.getRule();
        List<MahjongFanItem> fans = MahjongHandParser.fans(winner.getHand(), winner.getMelds(), rule, afterKong, lastTile);
        int totalFan = fans.stream().mapToInt(MahjongFanItem::getFan).sum();
        int perLoser = rule.getBaseScore() * totalFan;
        int[] deltas = new int[PLAYERS];
        for (int seat = 0; seat < PLAYERS; seat++)
        {
            if (seat != winner.getSeatNo() && (discarder == null || seat == discarder))
            {
                deltas[seat] -= perLoser;
                deltas[winner.getSeatNo()] += perLoser;
            }
        }
        applyKongScores(s, deltas);
        MahjongSettlement result = new MahjongSettlement();
        result.setDraw(false);
        result.setDiscarderSeat(discarder);
        result.setWinnerSeat(winner.getSeatNo());
        result.setFans(fans);
        result.setTotalFan(totalFan);
        result.setPerLoser(perLoser);
        result.setBaseScore(rule.getBaseScore());
        result.setDeltas(box(deltas));
        result.setWallLeft(s.getWall().size());
        String fanText = fans.stream().map(fan -> fan.getName() + " " + fan.getFan() + "番").collect(Collectors.joining("、"));
        String method = discarder == null ? " 自摸" : " 胡牌，" + displayName(s, discarder) + " 点炮";
        result.setEndReason(displayName(s, winner.getSeatNo()) + method + (afterKong ? "（杠上开花）" : "")
                + (lastTile ? "（海底捞月）" : "") + "：" + fanText + "，共 " + totalFan + " 番，"
                + (discarder == null ? "每家付 " : "点炮者付 ") + perLoser + " 分");
        applyDeltas(s, deltas);
        winner.setFanTotal(totalFan);
        winner.setWinner(true);
        ObjectNode hu = JSON.createObjectNode();
        hu.put("tile", discarder == null ? s.getDrawnTile() : s.getLastDiscard().getTile());
        if (discarder != null)
        {
            hu.put("from", discarder);
        }
        ArrayNode fanNodes = hu.putArray("fans");
        fans.forEach(fan -> fanNodes.add(fan.getCode() + ":" + fan.getFan()));
        hu.put("totalFan", totalFan);
        hu.put("perLoser", perLoser);
        hu.put("afterKong", afterKong);
        hu.put("lastTile", lastTile);
        hu.set("hand", JSON.valueToTree(winner.getHand()));
        audits.add(new MahjongAudit(winner.getSeatNo(), AUDIT_HU, hu.toString(), auto));
        settle(s, result, audits);
        log(s, winner.getSeatNo(), "胡牌！" + result.getEndReason());
    }

    /** 牌墙摸完流局（杠分开启时杠分仍计） */
    private void finishDraw(MahjongGameState s, List<MahjongAudit> audits)
    {
        int[] deltas = new int[PLAYERS];
        applyKongScores(s, deltas);
        MahjongSettlement result = new MahjongSettlement();
        result.setDraw(true);
        result.setFans(new ArrayList<>());
        result.setTotalFan(0);
        result.setPerLoser(0);
        result.setBaseScore(s.getRule().getBaseScore());
        result.setDeltas(box(deltas));
        result.setWallLeft(0);
        result.setEndReason("牌墙摸完，流局");
        applyDeltas(s, deltas);
        audits.add(new MahjongAudit(-1, AUDIT_DRAW_GAME, "{\"wall\":0}", false));
        settle(s, result, audits);
        log(s, -1, "牌墙摸完，流局");
    }

    private void settle(MahjongGameState s, MahjongSettlement result, List<MahjongAudit> audits)
    {
        s.setSettlement(result);
        s.setPhase(MahjongPhase.FINISHED);
        s.setFinished(true);
        s.setDeadline(0);
        s.setClaim(null);
        ObjectNode node = JSON.createObjectNode();
        node.put("wall", s.getWall().size());
        node.put("draw", result.isDraw());
        node.set("deltas", JSON.valueToTree(result.getDeltas()));
        ArrayNode hands = node.putArray("hands");
        for (MahjongPlayerState p : s.getPlayers())
        {
            ObjectNode item = hands.addObject();
            item.put("seat", p.getSeatNo());
            item.set("hand", JSON.valueToTree(p.getHand()));
            item.put("melds", p.getMelds().size());
        }
        audits.add(new MahjongAudit(-1, AUDIT_SETTLE, node.toString(), false));
    }

    /** 杠分（开关开启时每副杠向其余三家各收 kongScore；四家总和仍为 0） */
    private static void applyKongScores(MahjongGameState s, int[] deltas)
    {
        MahjongRuleConfig rule = s.getRule();
        if (!rule.isEnableKongScore() || rule.getKongScore() <= 0)
        {
            return;
        }
        for (int seat = 0; seat < PLAYERS; seat++)
        {
            int kongs = (int) s.player(seat).getMelds().stream().filter(MahjongMeld::isKong).count();
            if (kongs == 0)
            {
                continue;
            }
            deltas[seat] += kongs * rule.getKongScore() * (PLAYERS - 1);
            for (int other = 0; other < PLAYERS; other++)
            {
                if (other != seat)
                {
                    deltas[other] -= kongs * rule.getKongScore();
                }
            }
        }
    }

    // ==================== 工具 ====================

    private static boolean hasPeng(MahjongPlayerState p, String tile)
    {
        return p.getMelds().stream().anyMatch(meld -> meld.getKind() == MahjongMeldKind.PENG && tile.equals(meld.getTile()));
    }

    private static boolean isWildTile(MahjongGameState s, String tile)
    {
        return tile != null && tile.equals(s.wildTile());
    }

    private static void applyDeltas(MahjongGameState s, int[] deltas)
    {
        for (int seat = 0; seat < PLAYERS; seat++)
        {
            s.player(seat).setScore(deltas[seat]);
        }
    }

    private static List<Integer> box(int[] values)
    {
        List<Integer> result = new ArrayList<>(values.length);
        for (int value : values)
        {
            result.add(value);
        }
        return result;
    }

    private static Integer firstResponded(MahjongClaim claim, String response)
    {
        for (Integer seat : claim.getPending())
        {
            if (response.equals(claim.getResponses().get(seat)))
            {
                return seat;
            }
        }
        return null;
    }

    private static void removeCopies(List<String> hand, String tile, int copies)
    {
        int removed = 0;
        for (int i = 0; i < hand.size() && removed < copies; )
        {
            if (tile.equals(hand.get(i)))
            {
                hand.remove(i);
                removed++;
            }
            else
            {
                i++;
            }
        }
        if (removed != copies)
        {
            throw new ServiceException("手牌数量不足以完成该操作");
        }
    }

    private static MahjongPlayerState requireSeat(MahjongGameState s, int seat)
    {
        if (seat < 0 || seat >= s.getPlayers().size())
        {
            throw new ServiceException("座位不合法");
        }
        return s.player(seat);
    }

    private void log(MahjongGameState s, int seat, String text)
    {
        s.setLogSeq(s.getLogSeq() + 1);
        s.getLogs().add(new MahjongLog(s.getLogSeq(), seat, text));
        if (s.getLogs().size() > LOG_LIMIT)
        {
            s.getLogs().remove(0);
        }
    }

    private long deadline()
    {
        return System.currentTimeMillis() + actionTimeoutSeconds * 1000L;
    }
}
