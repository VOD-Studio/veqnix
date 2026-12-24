package com.lxq.cloud.module.game.nms.engine;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.lxq.cloud.module.game.nms.card.NmsCard;
import com.lxq.cloud.module.game.nms.card.NmsCardDef;
import com.lxq.cloud.module.game.nms.card.NmsCardRegistry;
import com.lxq.cloud.module.game.nms.enums.NmsAskKind;
import com.lxq.cloud.module.game.nms.enums.NmsCardType;
import com.lxq.cloud.module.game.nms.enums.NmsCamp;
import com.lxq.cloud.module.game.nms.enums.NmsPhase;
import com.lxq.cloud.module.game.nms.enums.NmsRole;
import com.lxq.cloud.module.game.nms.enums.NmsSuit;
import com.lxq.cloud.module.game.nms.enums.NmsTaskKind;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 牛马杀回合引擎（纯内存、无 Spring 依赖；单实例在房间条带锁内串行调用）。
 *
 * <p>模型：工作队列 + 单活跃询问/多人收集。公开入口 {@link #newGame} / {@link #act} /
 * {@link #reply} / {@link #onTimeout} 执行后调用 {@link #drain} 推进直到下一次挂起
 * （等待应答/收集）或终局。每个公开入口返回本次路径的审计行（服务层写 game_nms_move）。
 *
 * <p>服务端权威：所有合法性（轮次/阶段/存活/持牌/距离/次数/资金）在此校验，
 * 非法动作抛 {@link com.lxq.common.core.exception.ServiceException}（快照保持不变）。
 *
 * @author lxq
 */
@Slf4j
public class NmsEngine
{
    /** 角色配置：4~8 人的身份清单（doc v2.1 §1） */
    private static final Map<Integer, List<NmsRole>> ROLE_TABLE = Map.of(
            4, List.of(NmsRole.BOSS, NmsRole.LOYAL_STAFF, NmsRole.SLAVE_WORKER, NmsRole.SPY),
            5, List.of(NmsRole.BOSS, NmsRole.LOYAL_STAFF, NmsRole.SLAVE_WORKER, NmsRole.SLAVE_WORKER, NmsRole.SPY),
            6, List.of(NmsRole.BOSS, NmsRole.LOYAL_STAFF, NmsRole.SLAVE_WORKER, NmsRole.SLAVE_WORKER,
                    NmsRole.SLAVE_WORKER, NmsRole.SPY),
            7, List.of(NmsRole.BOSS, NmsRole.LOYAL_STAFF, NmsRole.LOYAL_STAFF, NmsRole.SLAVE_WORKER,
                    NmsRole.SLAVE_WORKER, NmsRole.SLAVE_WORKER, NmsRole.SPY),
            8, List.of(NmsRole.BOSS, NmsRole.LOYAL_STAFF, NmsRole.LOYAL_STAFF, NmsRole.SLAVE_WORKER,
                    NmsRole.SLAVE_WORKER, NmsRole.SLAVE_WORKER, NmsRole.SLAVE_WORKER, NmsRole.SPY));

    /** OKR 连锁攻击深度上限（防无限连锁） */
    private static final int MAX_CHAIN_DEPTH = 3;

    /**
     * 对局配置（限时 + 经济参数；数值由 application.yml 的 game.nms.* 注入，便于调平衡）。
     *
     * @param actionTimeoutSeconds 单步应答限时（秒）
     * @param playTimeoutSeconds   出牌阶段限时（秒）
     * @param lifeCost             每整圈每名员工的生活成本（元）
     * @param lifeCostToCompany    生活成本中转入公账的部分（其余视为消费离场，防公账单向通胀）
     */
    public record NmsGameConfig(int actionTimeoutSeconds, int playTimeoutSeconds, int lifeCost,
            int lifeCostToCompany)
    {
        /** 默认值兼容构造（测试/历史调用）：30s/60s/300 元/100 元入账 */
        public NmsGameConfig(int actionTimeoutSeconds, int playTimeoutSeconds)
        {
            this(actionTimeoutSeconds, playTimeoutSeconds, 300, 100);
        }
    }

    /** 审计行（服务层映射为 game_nms_move） */
    public record NmsAudit(int seat, String action, String detailJson, boolean auto)
    {
    }

    /** 动作请求（REST/WS/机器人三入口同构） */
    public record NmsActionReq(String action, List<Long> cardUids, Integer targetSeat, Integer targetSeatB,
            String skillCode, String slot, Integer money)
    {
        public static NmsActionReq of(String action)
        {
            return new NmsActionReq(action, null, null, null, null, null, null);
        }
    }

    /** 应答请求（活跃询问/收集提交） */
    public record NmsReplyReq(String choice, List<Long> cardUids, Integer payloadSeat, String skillCode,
            String slot)
    {
        public static NmsReplyReq decline()
        {
            return new NmsReplyReq("no", null, null, null, null);
        }
    }

    /** 开局座位入参（nickName=展示名：真人昵称/机器人"AI·xx"，引擎日志与提示一律用它） */
    public record NmsSeatInit(long userId, boolean bot, String botLevel, String nickName)
    {
        public NmsSeatInit(long userId, boolean bot, String botLevel)
        {
            this(userId, bot, botLevel, null);
        }
    }

    private final NmsGameConfig config;

    /** 本次公开调用的审计缓冲（条带锁内串行使用） */
    private final List<NmsAudit> audit = new ArrayList<>();

    public NmsEngine(NmsGameConfig config)
    {
        this.config = config;
    }

    private long askDeadline(boolean playPhase)
    {
        int seconds = playPhase ? config.playTimeoutSeconds() : config.actionTimeoutSeconds();
        return System.currentTimeMillis() + seconds * 1000L;
    }

    private void audit(int seat, String action, String detail, boolean auto)
    {
        audit.add(new NmsAudit(seat, action, detail, auto));
    }

    private void audit(int seat, String action, ObjectNode detail, boolean auto)
    {
        audit.add(new NmsAudit(seat, action, detail.toString(), auto));
    }

    // ==================================================================
    // 开局
    // ==================================================================

    /** 开新局：发身份/发牌/常驻卡收集/老板先手。调用方随后 drain 并持久化快照。 */
    public NmsGameState newGame(long roomId, List<NmsSeatInit> seats, String botLevel)
    {
        audit.clear();
        if (!ROLE_TABLE.containsKey(seats.size()))
        {
            throw new com.lxq.common.core.exception.ServiceException("牛马杀只支持 4~8 人");
        }
        NmsGameState s = new NmsGameState();
        s.setRoomId(roomId);
        s.setPlayerMode(seats.size());
        s.setBotLevel(botLevel == null ? "NORMAL" : botLevel);
        for (int i = 0; i < seats.size(); i++)
        {
            NmsSeatInit init = seats.get(i);
            NmsPlayerState p = new NmsPlayerState();
            p.setSeat(i);
            p.setUserId(init.userId());
            p.setBot(init.bot());
            p.setBotLevel(init.botLevel() == null ? s.getBotLevel() : init.botLevel());
            p.setNickName(init.nickName());
            s.getPlayers().add(p);
        }
        // 身份分配：安全随机洗牌（服务端权威）
        List<NmsRole> roles = new ArrayList<>(ROLE_TABLE.get(seats.size()));
        Collections.shuffle(roles, s.getRandom());
        for (int i = 0; i < roles.size(); i++)
        {
            NmsPlayerState p = s.getPlayers().get(i);
            p.setRole(roles.get(i));
            if (roles.get(i) == NmsRole.BOSS)
            {
                s.setBossSeat(i);
                p.setHp(NmsSupport.BOSS_HP);
                p.setMaxHp(NmsSupport.BOSS_HP);
                p.setMoney(0);
            }
            else
            {
                p.setHp(NmsSupport.STAFF_HP);
                p.setMaxHp(NmsSupport.STAFF_HP);
                p.setMoney(NmsSupport.STAFF_MONEY);
            }
        }
        s.setCompanyMoney(NmsSupport.BOSS_COMPANY_MONEY);
        s.setOwnerSeat(0);
        // 牌堆与始手牌
        s.setDrawPile(NmsCardRegistry.buildDeck());
        NmsCardRegistry.shuffle(s.getDrawPile(), s.getRandom());
        for (NmsPlayerState p : s.getPlayers())
        {
            for (int i = 0; i < 4; i++)
            {
                NmsCard card = NmsSupport.drawOne(s);
                if (card != null)
                {
                    p.getHand().add(card);
                }
            }
        }
        // 回合与阶段：老板先手（RULES_ISSUES 释义）
        s.setRound(1);
        s.setTurnSeat(s.getBossSeat());
        s.setRoundStartSeat(s.getBossSeat());
        s.setPhase(NmsPhase.PICK);
        NmsSupport.log(s, "system", "对局开始：全场共 " + s.getPlayerMode() + " 人，老板是 " + NmsSupport.seatName(s, s.getBossSeat())
                + "（明牌），公账 " + s.getCompanyMoney() + " 元");
        // 常驻卡 2 选 1（收集制；完成后队列续跑 START_TURN）
        offerSkillPicks(s, NmsSkillRegistry.NORMAL, "开局常驻卡 2 选 1");
        s.getQueue().add(task(NmsTaskKind.START_TURN, NmsSupport.obj().put("seat", s.getBossSeat())));
        return s;
    }

    /** 挂出常驻卡 2 选 1 收集（候选按座次固化进 ctx，超时默认选第一张；机器人立即提交） */
    private void offerSkillPicks(NmsGameState s, String level, String label)
    {
        ObjectNode ctx = NmsSupport.obj();
        ObjectNode offers = ctx.putObject("offers");
        for (NmsPlayerState p : NmsSupport.alivePlayers(s))
        {
            ArrayNode two = offers.putArray(String.valueOf(p.getSeat()));
            for (NmsSkillRegistry.NmsSkill skill : NmsSkillRegistry.offerTwo(level, p.getRole(), s.getRandom()))
            {
                two.add(skill.code());
            }
        }
        ctx.put("label", label);
        NmsInterop.NmsCollect collect = new NmsInterop.NmsCollect();
        collect.setKind(NmsAskKind.SKILL_PICK.name());
        collect.setDeadline(askDeadline(false));
        collect.setCtx(ctx);
        for (NmsPlayerState p : NmsSupport.alivePlayers(s))
        {
            collect.getPending().add(p.getSeat());
            if (p.isBot())
            {
                ArrayNode two = (ArrayNode) offers.path(String.valueOf(p.getSeat()));
                if (two.size() > 0)
                {
                    int index = s.getRandom().nextInt(100)
                            < ("SIMPLE".equals(p.getBotLevel()) ? 40 : 65)
                            ? Math.min(1, two.size() - 1) : 0;
                    collect.getReplies().put(p.getSeat(), NmsSupport.obj().put("code", two.get(index).asText()));
                    collect.getPending().remove((Integer) p.getSeat());
                }
            }
        }
        s.setCollect(collect);
        NmsSupport.log(s, "system", label + "进行中");
        // 全员机器人（或空场）时预填即完成，立刻应用选择并续跑队列
        if (collect.getPending().isEmpty())
        {
            finishCollect(s);
        }
    }

    private NmsInterop.NmsTask task(Enum<?> kind, JsonNode ctx)
    {
        return new NmsInterop.NmsTask(kind, ctx);
    }

    // ==================================================================
    // 公开入口：动作
    // ==================================================================

    /** 玩家主动作（出牌/结束/买牌/卖装备/技能/交易/借款；仅 PLAY 询问期间） */
    public List<NmsAudit> act(NmsGameState s, int seat, NmsActionReq req)
    {
        audit.clear();
        NmsPlayerState p = NmsSupport.player(s, seat);
        requireAsk(s, NmsAskKind.PLAY, seat, "当前不是你的出牌阶段");
        require(p.isAlive(), "你已出局");
        // 摘除出牌询问：动作进入结算链，链尾由 drain 自动重建 PLAY 询问（交易/借款除外）
        s.setAsk(null);
        switch (req.action() == null ? "" : req.action())
        {
            case "play_card" -> doPlayCard(s, p, req);
            case "end" -> doEndPlay(s, p, false);
            case "buy_draw" -> doBuyDraw(s, p);
            case "sell_equip" -> doSellEquip(s, p, req);
            case "use_skill" -> doUseSkill(s, p, req);
            case "trade" -> doTrade(s, p, req);
            case "borrow" -> doBorrow(s, p, req);
            default -> throw new com.lxq.common.core.exception.ServiceException("不支持的动作：" + req.action());
        }
        drain(s);
        return List.copyOf(audit);
    }

    // ==================================================================
    // 公开入口：应答
    // ==================================================================

    /** 询问应答（防御/救援/护盾/反击/反制/拼点/交易等 + 收集制提交） */
    public List<NmsAudit> reply(NmsGameState s, int seat, NmsReplyReq req)
    {
        audit.clear();
        boolean yes = "yes".equals(req.choice());
        // ---- 收集制（投票/选卡） ----
        if (s.getCollect() != null)
        {
            NmsInterop.NmsCollect collect = s.getCollect();
            require(collect.getPending().contains(seat), "你已提交或无需提交");
            switch (collect.getKind())
            {
                case "VOTE" -> {
                    require(req.payloadSeat() != null, "请选择暗投对象");
                    require(req.payloadSeat() != seat, "不能投自己");
                    require(NmsSupport.player(s, req.payloadSeat()).isAlive(), "对象已出局");
                    collect.getReplies().put(seat, NmsSupport.obj().put("target", req.payloadSeat()));
                }
                case "SKILL_PICK" -> {
                    ArrayNode two = (ArrayNode) collect.getCtx().path("offers").path(String.valueOf(seat));
                    boolean match = false;
                    for (JsonNode item : two)
                    {
                        if (req.skillCode() != null && req.skillCode().equals(item.asText()))
                        {
                            match = true;
                        }
                    }
                    require(match, "只能选择候选技能之一");
                    collect.getReplies().put(seat, NmsSupport.obj().put("code", req.skillCode()));
                }
                default -> throw new com.lxq.common.core.exception.ServiceException("未知的收集类型");
            }
            collect.getPending().remove((Integer) seat);
            if (collect.getPending().isEmpty())
            {
                finishCollect(s);
            }
            drain(s);
            return List.copyOf(audit);
        }
        // ---- 单活跃询问 ----
        NmsInterop.NmsAsk ask = s.getAsk();
        require(ask != null, "当前没有待应答的询问");
        require(ask.getSeat() == seat, "不是向你发起的询问");
        NmsPlayerState p = NmsSupport.player(s, seat);
        NmsAskKind kind = NmsAskKind.valueOf(ask.getKind());
        switch (kind)
        {
            case DISCARD -> {
                List<Long> uids = req.cardUids() == null ? List.of() : req.cardUids();
                int need = ask.getCtx().path("need").asInt();
                List<NmsCard> cards = takeFromHand(p, uids);
                require(cards.size() == need && uids.size() == need, "需要弃置 " + need + " 张手牌");
                cards.forEach(card -> NmsSupport.discard(s, card));
                NmsSupport.log(s, "action", NmsSupport.seatName(s, seat) + " 弃置了 " + need + " 张手牌");
                s.setAsk(null);
                s.getQueue().addFirst(task(NmsTaskKind.END_PHASE, NmsSupport.obj().put("seat", seat)));
            }
            case DODGE -> {
                s.setAsk(null);
                JsonNode ctx = ask.getCtx();
                if (yes)
                {
                    NmsCard card = takeSingle(p, req.cardUids(), NmsCardRegistry.WU_SUO);
                    NmsSupport.discard(s, card);
                    NmsSupport.tablePlay(s, seat, card, "打出");
                    NmsSupport.log(s, "action", NmsSupport.seatName(s, seat) + " 打出" + NmsSupport.cardName(NmsCardRegistry.WU_SUO)
                            + "抵消了攻击");
                    onDodged(s, ctx, p);
                }
                else
                {
                    NmsSupport.log(s, "action", NmsSupport.seatName(s, seat) + " 未响应");
                    queueHitAndAoe(s, ctx, true);
                }
            }
            case RESCUE -> {
                int dyingSeat = NmsSupport.ctxSeat(ask.getCtx(), "dying", seat);
                if (yes)
                {
                    if (NmsSkillRegistry.TUAN_DUI.equals(req.skillCode()))
                    {
                        require(req.cardUids() != null && req.cardUids().size() == 2, "团队协作需弃 2 张手牌");
                        List<NmsCard> cards = takeFromHand(p, req.cardUids());
                        require(cards.size() == 2, "所选牌不在你的手牌中");
                        cards.forEach(card -> NmsSupport.discard(s, card));
                        NmsSupport.tablePlay(s, seat, cards, "救援");
                        useSkillOnce(s, p, NmsSkillRegistry.TUAN_DUI);
                        NmsSupport.player(s, dyingSeat).setHp(1);
                        NmsSupport.log(s, "heal", NmsSupport.seatName(s, seat) + " 发动【团队协作】救回了 " + NmsSupport.seatName(s, dyingSeat));
                    }
                    else
                    {
                        NmsCard card = takeSingle(p, req.cardUids(), NmsCardRegistry.QING_JIA);
                        NmsSupport.discard(s, card);
                        NmsSupport.tablePlay(s, seat, card, "救援");
                        NmsPlayerState dying = NmsSupport.player(s, dyingSeat);
                        dying.setHp(1);
                        NmsSupport.log(s, "heal", NmsSupport.seatName(s, seat) + " 打出" + NmsSupport.cardName(NmsCardRegistry.QING_JIA)
                                + "救回了 " + NmsSupport.seatName(s, dyingSeat));
                        if (dying.isBoss())
                        {
                            // 救老板强制获公账 1000 元（不足发到空）
                            int bonus = Math.min(1000, Math.max(0, s.getCompanyMoney()));
                            if (bonus > 0)
                            {
                                NmsSupport.changeCompany(s, -bonus, "救援老板奖励");
                                NmsSupport.changeMoney(s, p, bonus, "救援老板奖励");
                            }
                        }
                    }
                }
                else
                {
                    NmsSupport.log(s, "action", NmsSupport.seatName(s, seat) + " 未救援 " + NmsSupport.seatName(s, dyingSeat));
                }
                if (NmsSupport.player(s, dyingSeat).getHp() > 0)
                {
                    s.setAsk(null);
                }
                else
                {
                    List<Integer> order = NmsSupport.ctxSeatList(ask.getCtx(), "order");
                    int idx = ask.getCtx().path("idx").asInt() + 1;
                    if (idx < order.size())
                    {
                        s.setAsk(rescueAsk(s, ask, dyingSeat, order, idx));
                    }
                    else
                    {
                        s.setAsk(null);
                        s.getQueue().addFirst(task(NmsTaskKind.DEATH, ask.getCtx()));
                    }
                }
            }
            case SHIELD -> {
                s.setAsk(null);
                if (yes)
                {
                    NmsCard card = takeSingle(p, req.cardUids(), null);
                    NmsSupport.discard(s, card);
                    NmsSupport.tablePlay(s, seat, card, "免伤");
                    NmsSupport.log(s, "action", NmsSupport.seatName(s, seat) + " 发动【摸鱼护盾】弃牌免伤");
                }
                else
                {
                    s.getQueue().addFirst(task(NmsTaskKind.APPLY_DAMAGE, ask.getCtx()));
                }
            }
            case RETALIATE -> {
                s.setAsk(null);
                if (yes)
                {
                    NmsCard card = takeSingle(p, req.cardUids(), null);
                    NmsSupport.discard(s, card);
                    NmsSupport.tablePlay(s, seat, card, "反击");
                    useRoundSkill(s, p, NmsSkillRegistry.SHUAI_GUO_GAO_SHOU);
                    int source = NmsSupport.ctxSeat(ask.getCtx(), "source", -1);
                    NmsSupport.log(s, "action", NmsSupport.seatName(s, seat) + " 发动【甩锅高手】反击 " + NmsSupport.seatName(s, source));
                    if (source >= 0 && NmsSupport.player(s, source).isAlive())
                    {
                        s.getQueue().addFirst(damageTask(s, source, 1, seat, "RETALIATE", true));
                    }
                }
                // 受伤者本身：hp>0 才会有反击询问（濒死优先已处理），无需续链
            }
            case PIERCE -> {
                s.setAsk(null);
                if (yes)
                {
                    NmsCard card = takeSingle(p, req.cardUids(), null);
                    NmsSupport.discard(s, card);
                    NmsSupport.tablePlay(s, seat, card, "铁腕");
                    useRoundSkill(s, p, NmsSkillRegistry.TIE_WAN);
                    NmsSupport.log(s, "action", NmsSupport.seatName(s, seat) + " 发动【铁腕管理】，攻击依然生效");
                    queueHitAndAoe(s, ask.getCtx(), true);
                }
            }
            case COUNTER -> {
                s.setAsk(null);
                JsonNode ctx = ask.getCtx();
                List<Integer> holders = NmsSupport.ctxSeatList(ctx, "holders");
                int idx = ctx.path("idx").asInt();
                if (yes)
                {
                    NmsCard card = takeSingle(p, req.cardUids(), NmsCardRegistry.YI_DU_BU_HUI);
                    NmsSupport.discard(s, card);
                    NmsSupport.tablePlay(s, seat, card, "反制");
                    NmsSupport.log(s, "action", NmsSupport.seatName(s, seat) + " 打出" + NmsSupport.cardName(NmsCardRegistry.YI_DU_BU_HUI)
                            + "，锦囊被抵消");
                }
                else
                {
                    idx++;
                    if (idx < holders.size())
                    {
                        s.setAsk(new NmsInterop.NmsAsk(NmsAskKind.COUNTER, holders.get(idx),
                                askDeadline(false), counterCtx(ctx, idx)));
                    }
                    else
                    {
                        NmsSupport.log(s, "action", "无人反制，锦囊继续结算");
                        s.getQueue().addFirst(task(NmsTaskKind.EXEC_INSTANT, stripWindow(ctx)));
                    }
                }
            }
            case OKR_CHAIN -> {
                s.setAsk(null);
                if (yes)
                {
                    NmsCard card = takeSingle(p, req.cardUids(), NmsCardRegistry.SHANG_QIANG);
                    int target = req.payloadSeat() == null ? NmsSupport.ctxSeat(ask.getCtx(), "tgt", -1)
                            : req.payloadSeat();
                    NmsPlayerState tgt = NmsSupport.player(s, target);
                    require(tgt.isAlive() && target != seat, "OKR 追加目标不合法");
                    require(!tgt.isImmuneTargets(), "目标处于免疫状态");
                    require(NmsSupport.inAttackRange(s, seat, target), "目标不在攻击范围");
                    NmsSupport.discard(s, card);
                    NmsSupport.tablePlay(s, seat, card, "OKR 追击");
                    NmsSupport.log(s, "action", NmsSupport.seatName(s, seat) + " 发动【OKR】追加攻击 " + NmsSupport.seatName(s, target));
                    int depth = ask.getCtx().path("depth").asInt(1);
                    s.getQueue().addFirst(attackTask(s, seat, target, card.uid(), true, depth + 1));
                }
            }
            case DUEL -> {
                s.setAsk(null);
                JsonNode ctx = ask.getCtx();
                int src = NmsSupport.ctxSeat(ctx, "src", -1);
                int tgt = NmsSupport.ctxSeat(ctx, "tgt", -1);
                if (yes)
                {
                    NmsCard card = takeSingle(p, req.cardUids(), NmsCardRegistry.WU_SUO);
                    NmsSupport.discard(s, card);
                    NmsSupport.tablePlay(s, seat, card, "单挑");
                    int next = seat == src ? tgt : src;
                    if (NmsSupport.player(s, next).isAlive())
                    {
                        ObjectNode nextCtx = NmsSupport.obj().put("src", src).put("tgt", tgt).put("whose", next);
                        s.setAsk(new NmsInterop.NmsAsk(NmsAskKind.DUEL, next, askDeadline(false), nextCtx));
                    }
                    else
                    {
                        // 对方已出局（可能被连锁伤害）→ 单挑结束
                        NmsSupport.log(s, "system", "对方已出局，单挑结束");
                    }
                }
                else
                {
                    int loser = seat;
                    int winner = loser == src ? tgt : src;
                    NmsSupport.log(s, "action", NmsSupport.seatName(s, loser) + " 单挑落败");
                    s.getQueue().addFirst(damageTask(s, loser, 1, winner, "DUEL", false));
                }
            }
            case ALIGN_PICK -> {
                JsonNode ctx = ask.getCtx();
                // 拼点不可拒绝：拒绝/无效选牌时随机一张参与（与超时同款），无手牌以 0 点参与
                NmsCard card = null;
                if (req.cardUids() != null && req.cardUids().size() == 1)
                {
                    card = p.findByUid(req.cardUids().get(0));
                }
                if (card == null && !p.getHand().isEmpty())
                {
                    card = p.getHand().remove(s.getRandom().nextInt(p.getHand().size()));
                }
                ObjectNode merged = (ObjectNode) ctx.deepCopy();
                String whose = NmsSupport.ctxStr(ctx, "whose", "tgt");
                if (card != null)
                {
                    // 拼点亮出的牌即时入弃牌堆（不残留任何引用）
                    NmsSupport.discard(s, card);
                    NmsSupport.tablePlay(s, seat, card, "拼点");
                    merged.put("src".equals(whose) ? "srcRank" : "tgtRank", NmsSupport.duelRank(s, p, card));
                    merged.put("src".equals(whose) ? "srcSuit" : "tgtSuit", card.suit().name());
                    merged.put("src".equals(whose) ? "srcRankShow" : "tgtRankShow", card.rank());
                }
                else
                {
                    merged.put("src".equals(whose) ? "srcRank" : "tgtRank", 0);
                    merged.put("src".equals(whose) ? "srcRankShow" : "tgtRankShow", 0);
                }
                String other = "src".equals(whose) ? "tgt" : "src";
                if (merged.has("srcRank") && merged.has("tgtRank"))
                {
                    s.setAsk(null);
                    s.getQueue().addFirst(task(NmsTaskKind.RESOLVE_ALIGN, merged));
                }
                else
                {
                    merged.put("whose", other);
                    s.setAsk(new NmsInterop.NmsAsk(NmsAskKind.ALIGN_PICK,
                            NmsSupport.ctxSeat(merged, other, seat), askDeadline(false), merged));
                }
            }
            case BORROW_BLADE -> {
                s.setAsk(null);
                JsonNode ctx = ask.getCtx();
                int src = NmsSupport.ctxSeat(ctx, "src", -1);
                int victim = NmsSupport.ctxSeat(ctx, "victim", -1);
                if (yes)
                {
                    NmsCard card = takeSingle(p, req.cardUids(), NmsCardRegistry.SHANG_QIANG);
                    require(NmsSupport.inAttackRange(s, seat, victim), "目标不在你的攻击范围");
                    NmsSupport.discard(s, card);
                    NmsSupport.tablePlay(s, seat, card, "被借刀");
                    NmsSupport.log(s, "action", NmsSupport.seatName(s, seat) + " 接受【借刀杀人】，攻击 " + NmsSupport.seatName(s, victim));
                    s.getQueue().addFirst(attackTask(s, seat, victim, card.uid(), true, 1));
                }
                else
                {
                    NmsCard weapon = p.getWeapon();
                    p.setWeapon(null);
                    NmsSupport.log(s, "action", NmsSupport.seatName(s, seat) + " 拒绝出强，武器交给 " + NmsSupport.seatName(s, src));
                    if (weapon != null)
                    {
                        NmsPlayerState giver = NmsSupport.player(s, src);
                        if (giver.getWeapon() != null)
                        {
                            NmsSupport.discard(s, giver.getWeapon());
                        }
                        giver.setWeapon(weapon);
                    }
                }
            }
            case TRADE_ANSWER -> {
                s.setAsk(null);
                JsonNode ctx = ask.getCtx();
                int from = NmsSupport.ctxSeat(ctx, "from", -1);
                NmsPlayerState giver = NmsSupport.player(s, from);
                if (yes)
                {
                    int money = ctx.path("money").asInt();
                    List<Long> uids = NmsSupport.ctxUidArray(ctx, "uids");
                    List<NmsCard> cards = takeFromHand(giver, uids);
                    require(cards.size() == uids.size(), "对方所选牌已变化，交易取消");
                    require(giver.getMoney() >= money, "对方资金已变化，交易取消");
                    // 原子交换（条带锁内全部成功）
                    if (money != 0)
                    {
                        NmsSupport.changeMoney(s, giver, -money, "交易支出");
                        NmsSupport.changeMoney(s, p, money, "交易收入");
                    }
                    cards.forEach(card -> p.getHand().add(card));
                    NmsSupport.log(s, "action", NmsSupport.seatName(s, from) + " 与 " + NmsSupport.seatName(s, seat) + " 完成交易");
                    audit(from, "TRADE", NmsSupport.obj().put("to", seat).put("money", money)
                            .set("uids", NmsSupport.uidArray(cards)), false);
                }
                else
                {
                    NmsSupport.log(s, "action", NmsSupport.seatName(s, seat) + " 拒绝了 " + NmsSupport.seatName(s, from) + " 的交易");
                }
                s.getQueue().addFirst(task(NmsTaskKind.PLAY_PHASE, NmsSupport.obj().put("seat", from)));
            }
            case BORROW_ANSWER -> {
                s.setAsk(null);
                JsonNode ctx = ask.getCtx();
                int debtor = NmsSupport.ctxSeat(ctx, "debtor", -1);
                int amount = ctx.path("amount").asInt();
                if (yes)
                {
                    require(p.getMoney() >= amount, "你的存款已不足以出借");
                    NmsSupport.changeMoney(s, p, -amount, "借款支出");
                    NmsSupport.changeMoney(s, NmsSupport.player(s, debtor), amount, "借款收入");
                    if (NmsSupport.player(s, debtor).getMoney() >= 0)
                    {
                        NmsSupport.player(s, debtor).setInDebt(false);
                    }
                    NmsSupport.log(s, "money", NmsSupport.seatName(s, seat) + " 借给 " + NmsSupport.seatName(s, debtor) + " " + amount + " 元");
                }
                s.getQueue().addFirst(task(NmsTaskKind.PLAY_PHASE, NmsSupport.obj().put("seat", debtor)));
            }
            case BOSS_TIE -> {
                JsonNode ctx = ask.getCtx();
                int target = req.payloadSeat() == null ? -1 : req.payloadSeat();
                String stage = NmsSupport.ctxStr(ctx, "stage", "high");
                ArrayNode tied = (ArrayNode) ctx.path("high".equals(stage) ? "highTied" : "lowTied");
                boolean valid = false;
                for (JsonNode item : tied)
                {
                    if (item.asInt() == target)
                    {
                        valid = true;
                    }
                }
                require(valid, "只能在平票玩家中指定");
                ObjectNode merged = (ObjectNode) ctx.deepCopy();
                if ("high".equals(stage))
                {
                    merged.put("highSeat", target);
                }
                else
                {
                    merged.put("lowSeat", target);
                }
                boolean needHigh = !merged.has("highSeat") && merged.path("highTied").size() > 1;
                boolean needLow = !merged.has("lowSeat") && merged.path("lowTied").size() > 1;
                s.setAsk(null);
                if (needHigh || needLow)
                {
                    merged.put("stage", needHigh ? "high" : "low");
                    s.setAsk(new NmsInterop.NmsAsk(NmsAskKind.BOSS_TIE, s.getBossSeat(), askDeadline(false), merged));
                }
                else
                {
                    s.getQueue().addFirst(task(NmsTaskKind.VOTE_RESOLVE2, merged));
                }
            }
            case BOSS_FINE -> {
                s.setAsk(null);
                if (yes && req.payloadSeat() != null)
                {
                    NmsPlayerState victim = NmsSupport.player(s, req.payloadSeat());
                    require(victim.isAlive(), "对象已出局");
                    int fine = Math.min(1000, Math.max(0, victim.getMoney()));
                    NmsSupport.changeMoney(s, victim, -fine, "老板追加罚款");
                    NmsSupport.changeCompany(s, fine, "老板追加罚款");
                    checkBossBankrupt(s);
                    NmsSupport.log(s, "money", "老板对 " + NmsSupport.seatName(s, req.payloadSeat()) + " 追加罚款 " + fine + " 元");
                }
                // 队列已垫新回合 START_TURN（整圈结算入队），无需再推 NEXT_TURN
            }
            default -> throw new com.lxq.common.core.exception.ServiceException("该询问不支持应答操作");
        }
        drain(s);
        return List.copyOf(audit);
    }

    // ==================================================================
    // 公开入口：超时
    // ==================================================================

    /** 超时默认处理（服务层定时器触发）：收集补缺省值；单询问按类型缺省 */
    public List<NmsAudit> onTimeout(NmsGameState s)
    {
        audit.clear();
        if (s.getCollect() != null)
        {
            NmsInterop.NmsCollect collect = s.getCollect();
            NmsSupport.log(s, "system", "收集超时，未提交者按缺省处理");
            for (Integer seat : new ArrayList<>(collect.getPending()))
            {
                switch (collect.getKind())
                {
                    case "VOTE" -> collect.getReplies().put(seat, NmsSupport.obj().put("abstain", true));
                    case "SKILL_PICK" -> {
                        ArrayNode two = (ArrayNode) collect.getCtx().path("offers").path(String.valueOf(seat));
                        String code = two.size() > 0 ? two.get(0).asText() : null;
                        collect.getReplies().put(seat, NmsSupport.obj().put("code", code));
                    }
                    default -> {
                    }
                }
            }
            collect.getPending().clear();
            finishCollect(s);
            drain(s);
            return List.copyOf(audit);
        }
        if (s.getAsk() == null)
        {
            return List.of();
        }
        NmsInterop.NmsAsk ask = s.getAsk();
        NmsAskKind kind = NmsAskKind.valueOf(ask.getKind());
        int seat = ask.getSeat();
        JsonNode ctx = ask.getCtx();
        NmsSupport.log(s, "system", NmsSupport.seatName(s, seat) + " 超时，按默认处理");
        s.setAsk(null);
        switch (kind)
        {
            case PLAY -> {
                NmsPlayerState p = NmsSupport.player(s, seat);
                audit(seat, "END_PLAY", NmsSupport.obj().put("auto", true), true);
                if (p.isInDebt() && p.getMoney() < 0)
                {
                    NmsSupport.log(s, "death", NmsSupport.seatName(s, seat) + " 负债未能补齐，破产离职");
                    s.getQueue().addFirst(bankruptDeath(s, seat));
                }
                else
                {
                    s.getQueue().addFirst(task(NmsTaskKind.DISCARD_PHASE, NmsSupport.obj().put("seat", seat)));
                }
            }
            case DISCARD -> {
                NmsPlayerState p = NmsSupport.player(s, seat);
                int need = ctx.path("need").asInt();
                for (int i = 0; i < need && !p.getHand().isEmpty(); i++)
                {
                    NmsSupport.discard(s, p.getHand().remove(p.getHand().size() - 1));
                }
                NmsSupport.log(s, "action", NmsSupport.seatName(s, seat) + " 超时自动弃牌");
                s.getQueue().addFirst(task(NmsTaskKind.END_PHASE, NmsSupport.obj().put("seat", seat)));
            }
            case DODGE -> queueHitAndAoe(s, ctx, true);
            case RESCUE -> {
                int dyingSeat = NmsSupport.ctxSeat(ctx, "dying", seat);
                NmsSupport.log(s, "action", NmsSupport.seatName(s, seat) + " 未救援 " + NmsSupport.seatName(s, dyingSeat) + "（超时）");
                if (NmsSupport.player(s, dyingSeat).getHp() <= 0)
                {
                    List<Integer> order = NmsSupport.ctxSeatList(ctx, "order");
                    int idx = ctx.path("idx").asInt() + 1;
                    if (idx < order.size())
                    {
                        s.setAsk(rescueAsk(s, ask, dyingSeat, order, idx));
                    }
                    else
                    {
                        s.getQueue().addFirst(task(NmsTaskKind.DEATH, ctx));
                    }
                }
            }
            case SHIELD -> s.getQueue().addFirst(task(NmsTaskKind.APPLY_DAMAGE, ctx));
            case RETALIATE, PIERCE -> {
                // 未响应：无后续（攻击已被抵消 / 不反击）
            }
            case COUNTER -> {
                List<Integer> holders = NmsSupport.ctxSeatList(ctx, "holders");
                int idx = ctx.path("idx").asInt() + 1;
                if (idx < holders.size())
                {
                    s.setAsk(new NmsInterop.NmsAsk(NmsAskKind.COUNTER, holders.get(idx),
                            askDeadline(false), counterCtx(ctx, idx)));
                }
                else
                {
                    NmsSupport.log(s, "action", "无人反制，锦囊继续结算");
                    s.getQueue().addFirst(task(NmsTaskKind.EXEC_INSTANT, stripWindow(ctx)));
                }
            }
            case OKR_CHAIN -> {
                // 放弃追加攻击
            }
            case DUEL -> {
                int src = NmsSupport.ctxSeat(ctx, "src", -1);
                int tgt = NmsSupport.ctxSeat(ctx, "tgt", -1);
                int winner = seat == src ? tgt : src;
                NmsSupport.log(s, "action", NmsSupport.seatName(s, seat) + " 单挑落败（超时）");
                s.getQueue().addFirst(damageTask(s, seat, 1, winner, "DUEL", false));
            }
            case ALIGN_PICK -> {
                // 随机选 1 张参与拼点；无手牌以 0 点参与
                NmsPlayerState p = NmsSupport.player(s, seat);
                ObjectNode merged = (ObjectNode) ctx.deepCopy();
                String whose = NmsSupport.ctxStr(ctx, "whose", "tgt");
                if (!p.getHand().isEmpty())
                {
                    NmsCard card = p.getHand().remove(s.getRandom().nextInt(p.getHand().size()));
                    NmsSupport.discard(s, card);
                    NmsSupport.tablePlay(s, seat, card, "拼点");
                    merged.put("src".equals(whose) ? "srcRank" : "tgtRank", NmsSupport.duelRank(s, p, card));
                    merged.put("src".equals(whose) ? "srcRankShow" : "tgtRankShow", card.rank());
                }
                else
                {
                    merged.put("src".equals(whose) ? "srcRank" : "tgtRank", 0);
                    merged.put("src".equals(whose) ? "srcRankShow" : "tgtRankShow", 0);
                }
                String other = "src".equals(whose) ? "tgt" : "src";
                if (merged.has("srcRank") && merged.has("tgtRank"))
                {
                    s.getQueue().addFirst(task(NmsTaskKind.RESOLVE_ALIGN, merged));
                }
                else
                {
                    merged.put("whose", other);
                    s.setAsk(new NmsInterop.NmsAsk(NmsAskKind.ALIGN_PICK,
                            NmsSupport.ctxSeat(merged, other, seat), askDeadline(false), merged));
                }
            }
            case BORROW_BLADE -> {
                int src = NmsSupport.ctxSeat(ctx, "src", -1);
                NmsCard weapon = NmsSupport.player(s, seat).getWeapon();
                NmsSupport.player(s, seat).setWeapon(null);
                if (weapon != null)
                {
                    NmsPlayerState giver = NmsSupport.player(s, src);
                    if (giver.getWeapon() != null)
                    {
                        NmsSupport.discard(s, giver.getWeapon());
                    }
                    giver.setWeapon(weapon);
                }
                NmsSupport.log(s, "action", NmsSupport.seatName(s, seat) + " 超时交械");
            }
            case TRADE_ANSWER -> {
                int from = NmsSupport.ctxSeat(ctx, "from", seat);
                NmsSupport.log(s, "action", NmsSupport.seatName(s, seat) + " 未响应交易");
                s.getQueue().addFirst(task(NmsTaskKind.PLAY_PHASE, NmsSupport.obj().put("seat", from)));
            }
            case BORROW_ANSWER -> {
                int debtor = NmsSupport.ctxSeat(ctx, "debtor", seat);
                NmsSupport.log(s, "action", NmsSupport.seatName(s, seat) + " 未响应借款");
                s.getQueue().addFirst(task(NmsTaskKind.PLAY_PHASE, NmsSupport.obj().put("seat", debtor)));
            }
            case BOSS_TIE -> {
                ObjectNode merged = (ObjectNode) ctx.deepCopy();
                String stage = NmsSupport.ctxStr(ctx, "stage", "high");
                ArrayNode tied = (ArrayNode) ctx.path("high".equals(stage) ? "highTied" : "lowTied");
                int pick = tied.size() > 0 ? tied.get(s.getRandom().nextInt(tied.size())).asInt() : -1;
                if ("high".equals(stage))
                {
                    merged.put("highSeat", pick);
                }
                else
                {
                    merged.put("lowSeat", pick);
                }
                boolean needHigh = !merged.has("highSeat") && merged.path("highTied").size() > 1;
                boolean needLow = !merged.has("lowSeat") && merged.path("lowTied").size() > 1;
                if (needHigh || needLow)
                {
                    merged.put("stage", needHigh ? "high" : "low");
                    s.setAsk(new NmsInterop.NmsAsk(NmsAskKind.BOSS_TIE, s.getBossSeat(), askDeadline(false), merged));
                }
                else
                {
                    s.getQueue().addFirst(task(NmsTaskKind.VOTE_RESOLVE2, merged));
                }
            }
            case BOSS_FINE -> {
                // 队列已垫新回合 START_TURN（整圈结算入队），无需再推 NEXT_TURN
            }
            default -> {
            }
        }
        drain(s);
        return List.copyOf(audit);
    }

    // ==================================================================
    // 出牌动作实现
    // ==================================================================

    private void doPlayCard(NmsGameState s, NmsPlayerState p, NmsActionReq req)
    {
        List<Long> uids = req.cardUids() == null || req.cardUids().isEmpty() ? List.of() : req.cardUids();
        require(!uids.isEmpty() && uids.size() == 1, "每次只能使用 1 张牌");
        NmsCard card = takeSingle(p, uids, null);
        NmsCardDef def = NmsCardRegistry.def(card.code());
        int target = req.targetSeat() == null ? -1 : req.targetSeat();
        audit(p.getSeat(), "PLAY", NmsSupport.obj().put("code", card.code())
                .put("target", target).put("uid", card.uid()), false);
        switch (card.code())
        {
            case NmsCardRegistry.SHANG_QIANG -> {
                require(!p.isForbidAttack(), "你被禁止【上强度】（误杀惩罚中）");
                require(p.getUpperUsed() < 1, "【上强度】每回合只能使用 1 张");
                NmsPlayerState tgt = requireTarget(s, p, target, true, true, false);
                p.setUpperUsed(p.getUpperUsed() + 1);
                p.setAttackedThisTurn(true);
                NmsSupport.discard(s, card);
                NmsSupport.log(s, "action", NmsSupport.seatName(s, p.getSeat()) + " 对 " + NmsSupport.seatName(s, target) + " 使用"
                        + NmsSupport.cardName(card.code()));
                s.getQueue().addFirst(attackTask(s, p.getSeat(), target, card.uid(), false, 1));
            }
            case NmsCardRegistry.MO_YU, NmsCardRegistry.QING_JIA -> {
                require(p.getHp() < p.getMaxHp(), "体力已满，无需回复");
                NmsSupport.discard(s, card);
                p.setHp(Math.min(p.getMaxHp(), p.getHp() + 1));
                NmsSupport.log(s, "heal", NmsSupport.seatName(s, p.getSeat()) + " 用" + NmsSupport.cardName(card.code()) + "回复 1 点体力");
            }
            case NmsCardRegistry.WU_SUO, NmsCardRegistry.YI_DU_BU_HUI ->
                    throw new com.lxq.common.core.exception.ServiceException("该牌只能在响应时打出");
            case NmsCardRegistry.CHU_LAI_DAN_TIAO -> {
                requireTarget(s, p, target, true, false, false);
                NmsSupport.discard(s, card);
                NmsSupport.log(s, "action", NmsSupport.seatName(s, p.getSeat()) + " 对 " + NmsSupport.seatName(s, target) + " 使用"
                        + NmsSupport.cardName(card.code()));
                counterWindow(s, NmsSupport.obj().put("code", card.code())
                        .put("src", p.getSeat()).put("tgt", target));
            }
            case NmsCardRegistry.JIN_WAN_JIA_BAN -> {
                NmsSupport.discard(s, card);
                NmsSupport.log(s, "action", NmsSupport.seatName(s, p.getSeat()) + " 使用" + NmsSupport.cardName(card.code())
                        + "，全员加班！");
                counterWindow(s, aoePayload(s, p.getSeat(), card.code()));
            }
            case NmsCardRegistry.GONG_ZUO_BU_BAO_HE -> {
                NmsSupport.discard(s, card);
                NmsSupport.log(s, "action", NmsSupport.seatName(s, p.getSeat()) + " 使用" + NmsSupport.cardName(card.code()));
                counterWindow(s, aoePayload(s, p.getSeat(), card.code()));
            }
            case NmsCardRegistry.HUA_DA_BING -> {
                NmsSupport.discard(s, card);
                NmsSupport.log(s, "action", NmsSupport.seatName(s, p.getSeat()) + " 使用" + NmsSupport.cardName(card.code()));
                counterWindow(s, NmsSupport.obj().put("code", card.code()).put("src", p.getSeat()));
            }
            case NmsCardRegistry.QIANG_GONG -> {
                boolean noLimit = p.hasSkill(NmsSkillRegistry.YUE_JI);
                requireTarget(s, p, target, true, false, !noLimit);
                NmsPlayerState tgt = NmsSupport.player(s, target);
                require(tgt.getHand().size() + countEquips(tgt) > 0, "目标没有可抢的牌");
                NmsSupport.discard(s, card);
                NmsSupport.log(s, "action", NmsSupport.seatName(s, p.getSeat()) + " 对 " + NmsSupport.seatName(s, target) + " 使用"
                        + NmsSupport.cardName(card.code()));
                counterWindow(s, NmsSupport.obj().put("code", card.code())
                        .put("src", p.getSeat()).put("tgt", target)
                        .put("slot", req.slot() == null ? "" : req.slot()));
            }
            case NmsCardRegistry.SHUAI_GUO -> {
                requireTarget(s, p, target, true, false, false);
                NmsPlayerState tgt = NmsSupport.player(s, target);
                require(tgt.getHand().size() + countEquips(tgt) + tgt.getJudgeArea().size() > 0, "目标没有可拆的牌");
                NmsSupport.discard(s, card);
                NmsSupport.log(s, "action", NmsSupport.seatName(s, p.getSeat()) + " 对 " + NmsSupport.seatName(s, target) + " 使用"
                        + NmsSupport.cardName(card.code()));
                counterWindow(s, NmsSupport.obj().put("code", card.code())
                        .put("src", p.getSeat()).put("tgt", target)
                        .put("slot", req.slot() == null ? "" : req.slot()));
            }
            case NmsCardRegistry.JIE_DAO_SHA_REN -> {
                NmsPlayerState tgt = requireTarget(s, p, target, true, false, false);
                require(tgt.getWeapon() != null, "目标没有装备武器");
                int victim = req.targetSeatB() == null ? -1 : req.targetSeatB();
                require(victim >= 0 && victim != target, "请指定被借刀攻击的对象");
                require(NmsSupport.player(s, victim).isAlive(), "对象已出局");
                require(NmsSupport.inAttackRange(s, target, victim), "对象不在目标的攻击范围内");
                NmsSupport.discard(s, card);
                NmsSupport.log(s, "action", NmsSupport.seatName(s, p.getSeat()) + " 对 " + NmsSupport.seatName(s, target) + " 使用"
                        + NmsSupport.cardName(card.code()) + "，指向 " + NmsSupport.seatName(s, victim));
                counterWindow(s, NmsSupport.obj().put("code", card.code())
                        .put("src", p.getSeat()).put("tgt", target).put("victim", victim));
            }
            case NmsCardRegistry.DAI_XIN_LA_SHI -> {
                require(target < 0 || target == p.getSeat(), "只能对自己使用");
                NmsSupport.discard(s, card);
                p.setImmuneTargets(true);
                NmsSupport.draw(s, p, 2, "带薪拉屎");
                NmsSupport.log(s, "action", NmsSupport.seatName(s, p.getSeat()) + " " + NmsSupport.cardName(card.code())
                        + "，结束出牌并免疫到下回合");
                doEndPlay(s, p, false);
            }
            case NmsCardRegistry.HUI_YI_DUI_QI -> {
                requireTarget(s, p, target, true, false, false);
                NmsPlayerState tgt = NmsSupport.player(s, target);
                require(!tgt.getHand().isEmpty() && !p.getHand().isEmpty(), "双方都需要至少 1 张手牌");
                NmsSupport.discard(s, card);
                NmsSupport.log(s, "action", NmsSupport.seatName(s, p.getSeat()) + " 对 " + NmsSupport.seatName(s, target) + " 使用"
                        + NmsSupport.cardName(card.code()));
                ObjectNode payload = NmsSupport.obj().put("code", card.code())
                        .put("src", p.getSeat()).put("tgt", target)
                        .put("mode", "FINE").put("whose", "tgt");
                counterWindow(s, payload);
            }
            case NmsCardRegistry.TIAO_XIU, NmsCardRegistry.BO_HUI_SHEN_PI, NmsCardRegistry.BEI_GUO -> {
                requireTarget(s, p, target, true, false, false);
                NmsPlayerState tgt = NmsSupport.player(s, target);
                boolean duplicated = tgt.getJudgeArea().stream()
                        .anyMatch(item -> item.code().equals(card.code()));
                require(!duplicated, "目标判定区已有同名延时锦囊");
                NmsSupport.log(s, "action", NmsSupport.seatName(s, p.getSeat()) + " 将" + NmsSupport.cardName(card.code())
                        + "置于 " + NmsSupport.seatName(s, target) + " 的判定区");
                tgt.getJudgeArea().add(card);
            }
            default -> {
                if (def.type() == NmsCardType.EQUIPMENT)
                {
                    String slot = def.slot().name();
                    NmsCard old = NmsSupport.takeEquip(p, slot);
                    if (old != null)
                    {
                        NmsSupport.discard(s, old);
                    }
                    NmsSupport.setEquip(p, slot, card);
                    NmsSupport.log(s, "action", NmsSupport.seatName(s, p.getSeat()) + " 装备了" + NmsSupport.cardName(card.code()));
                }
                else
                {
                    throw new com.lxq.common.core.exception.ServiceException("暂不支持使用该牌：" + def.name());
                }
            }
        }
        // 桌面出牌记录（成功使用的牌即公开信息，前端中央出牌区展示）
        NmsSupport.tablePlay(s, p.getSeat(), card, def.type() == NmsCardType.EQUIPMENT ? "装备" : "使用");
    }

    /** AOE 载荷（其他存活玩家按行动顺位） */
    private ObjectNode aoePayload(NmsGameState s, int src, String code)
    {
        ObjectNode payload = NmsSupport.obj().put("code", code).put("src", src);
        ArrayNode others = payload.putArray("others");
        NmsSupport.aliveFrom(s, src).stream().filter(seat -> seat != src).forEach(others::add);
        return payload;
    }

    private void doEndPlay(NmsGameState s, NmsPlayerState p, boolean auto)
    {
        audit(p.getSeat(), "END_PLAY", NmsSupport.obj().put("auto", auto), auto);
        s.setAsk(null);
        if (p.isInDebt() && p.getMoney() < 0)
        {
            NmsSupport.log(s, "death", NmsSupport.seatName(s, p.getSeat()) + " 负债未能补齐，破产离职");
            s.getQueue().addFirst(bankruptDeath(s, p.getSeat()));
            return;
        }
        s.getQueue().addFirst(task(NmsTaskKind.DISCARD_PHASE, NmsSupport.obj().put("seat", p.getSeat())));
    }

    private void doBuyDraw(NmsGameState s, NmsPlayerState p)
    {
        require(p.getBuyDrawUsed() < 1, "消费摸牌每回合限 1 次");
        if (p.isBoss())
        {
            require(s.getCompanyMoney() >= NmsSupport.BUY_DRAW_PRICE, "公账余额不足");
            NmsSupport.changeCompany(s, -NmsSupport.BUY_DRAW_PRICE, "消费摸牌");
            checkBossBankrupt(s);
        }
        else
        {
            require(p.getMoney() >= NmsSupport.BUY_DRAW_PRICE, "存款不足");
            NmsSupport.changeMoney(s, p, -NmsSupport.BUY_DRAW_PRICE, "消费摸牌");
        }
        p.setBuyDrawUsed(p.getBuyDrawUsed() + 1);
        NmsSupport.draw(s, p, 1, "消费摸牌");
    }

    private void doSellEquip(NmsGameState s, NmsPlayerState p, NmsActionReq req)
    {
        require(p.isInDebt(), "只有负债状态可以变卖装备自救");
        require(req.slot() != null && !req.slot().isBlank(), "请选择要变卖的装备槽");
        NmsCard card = NmsSupport.takeEquip(p, req.slot());
        require(card != null, "该槽位没有装备");
        NmsSupport.discard(s, card);
        NmsSupport.changeMoney(s, p, NmsSupport.SELL_EQUIP_PRICE, "变卖装备");
        if (p.getMoney() >= 0)
        {
            p.setInDebt(false);
        }
        NmsSupport.log(s, "money", NmsSupport.seatName(s, p.getSeat()) + " 变卖装备得 " + NmsSupport.SELL_EQUIP_PRICE + " 元");
    }

    private void doUseSkill(NmsGameState s, NmsPlayerState p, NmsActionReq req)
    {
        String code = req.skillCode();
        require(code != null, "缺少技能编码");
        require(p.hasSkill(code), "你没有该常驻技能");
        int target = req.targetSeat() == null ? -1 : req.targetSeat();
        switch (code)
        {
            case NmsSkillRegistry.GU_QUAN -> {
                requireOnce(s, p, code);
                require(s.getCompanyMoney() >= 1000, "公账余额不足");
                NmsPlayerState tgt = requireTarget(s, p, target, true, false, false);
                useSkillOnce(s, p, code);
                NmsSupport.changeCompany(s, -1000, "股权激励");
                checkBossBankrupt(s);
                NmsSupport.draw(s, tgt, 2, "股权激励");
                NmsSupport.log(s, "system", "老板发动【股权激励】，" + NmsSupport.seatName(s, target) + " 摸 2 张牌");
            }
            case NmsSkillRegistry.KONG_JIANG -> {
                requireOnce(s, p, code);
                require(!p.isForbidAttack(), "你被禁止攻击");
                require(req.cardUids() != null && req.cardUids().size() == 2, "需弃 2 张手牌");
                List<NmsCard> cards = takeFromHand(p, req.cardUids());
                require(cards.size() == 2, "所选牌不在你的手牌中");
                NmsPlayerState tgt = requireTarget(s, p, target, true, true, false);
                useSkillOnce(s, p, code);
                cards.forEach(card -> NmsSupport.discard(s, card));
                p.setAttackedThisTurn(true);
                NmsSupport.log(s, "action", NmsSupport.seatName(s, p.getSeat()) + " 发动【空降高管】攻击 " + NmsSupport.seatName(s, target));
                s.getQueue().addFirst(attackTask(s, p.getSeat(), target, 0, true, 1));
            }
            case NmsSkillRegistry.JIA_XIN -> {
                requireOnce(s, p, code);
                require(!p.isBoss(), "老板无需谈判加薪");
                NmsPlayerState boss = NmsSupport.player(s, s.getBossSeat());
                require(boss.isAlive() && !boss.getHand().isEmpty(), "老板不在场或没有手牌");
                require(!p.getHand().isEmpty(), "你没有手牌");
                useSkillOnce(s, p, code);
                NmsSupport.log(s, "action", NmsSupport.seatName(s, p.getSeat()) + " 发动【加薪谈判】");
                s.getQueue().addFirst(task(NmsTaskKind.EXEC_INSTANT, NmsSupport.obj()
                        .put("code", NmsSkillRegistry.JIA_XIN)
                        .put("src", p.getSeat()).put("tgt", s.getBossSeat())
                        .put("mode", "JIA_XIN").put("whose", "tgt")));
            }
            case NmsSkillRegistry.LI_ZHI_WEI_XIE -> {
                requireOnce(s, p, code);
                require(p.getHp() <= 2, "体力 ≤2 才能发动");
                useSkillOnce(s, p, code);
                int take = Math.min(1000, Math.max(0, s.getCompanyMoney()));
                NmsSupport.changeCompany(s, -take, "离职威胁");
                checkBossBankrupt(s);
                NmsSupport.changeMoney(s, p, take, "离职威胁");
                NmsSupport.draw(s, p, 1, "离职威胁");
                NmsSupport.log(s, "money", NmsSupport.seatName(s, p.getSeat()) + " 发动【离职威胁】从公账取走 " + take + " 元");
            }
            default -> throw new com.lxq.common.core.exception.ServiceException("该技能不能主动发动");
        }
    }

    private void doTrade(NmsGameState s, NmsPlayerState p, NmsActionReq req)
    {
        int target = req.targetSeat() == null ? -1 : req.targetSeat();
        NmsPlayerState tgt = requireTarget(s, p, target, true, false, false);
        int money = req.money() == null ? 0 : req.money();
        require(money >= 0 && money <= 10000, "交易金额不合法");
        require(p.getMoney() >= money, "你的存款不足");
        List<Long> uids = req.cardUids() == null ? List.of() : req.cardUids();
        require(money > 0 || !uids.isEmpty(), "交易不能为空");
        for (Long uid : new HashSet<>(uids))
        {
            require(p.findByUid(uid) != null, "所选牌不在你的手牌中");
        }
        NmsSupport.log(s, "action", NmsSupport.seatName(s, p.getSeat()) + " 向 " + NmsSupport.seatName(s, target) + " 发起交易");
        ObjectNode ctx = NmsSupport.obj().put("from", p.getSeat()).put("money", money);
        ArrayNode uidArr = ctx.putArray("uids");
        uids.forEach(uidArr::add);
        s.setAsk(new NmsInterop.NmsAsk(NmsAskKind.TRADE_ANSWER, target, askDeadline(false), ctx));
    }

    private void doBorrow(NmsGameState s, NmsPlayerState p, NmsActionReq req)
    {
        require(p.isInDebt() && p.getMoney() < 0, "只有严重负债可以发起借款");
        int target = req.targetSeat() == null ? -1 : req.targetSeat();
        NmsPlayerState tgt = requireTarget(s, p, target, true, false, false);
        int amount = req.money() == null ? 0 : req.money();
        require(amount > 0 && amount % 500 == 0 && amount <= 2000, "借款金额须为 500 的倍数且不超过 2000");
        require(tgt.getMoney() >= amount, "对方存款不足");
        NmsSupport.log(s, "action", NmsSupport.seatName(s, p.getSeat()) + " 向 " + NmsSupport.seatName(s, target) + " 借款 " + amount + " 元");
        s.setAsk(new NmsInterop.NmsAsk(NmsAskKind.BORROW_ANSWER, target, askDeadline(false),
                NmsSupport.obj().put("debtor", p.getSeat()).put("amount", amount)));
    }

    // ==================================================================
    // drain 与任务执行
    // ==================================================================

    /** 推进工作队列直到挂起（询问/未交齐的收集）或终局；队列空闲且处于 PLAY 阶段则自动挂出出牌询问 */
    public void drain(NmsGameState s)
    {
        int guard = 0;
        while (!s.isFinished() && guard++ < 500)
        {
            if ((s.getCollect() != null && s.getCollect().getPending() != null
                    && !s.getCollect().getPending().isEmpty()) || s.getAsk() != null)
            {
                return; // 等待收集/应答（机器人由服务层调度）；pending 已空的收集不挂起——
                // （投票收集交齐后由 VOTE_RESOLVE 任务消费，doVoteResolve 负责清空）
            }
            NmsInterop.NmsTask t = s.getQueue().poll();
            if (t == null)
            {
                if (s.getPhase() == NmsPhase.PLAY)
                {
                    NmsPlayerState current = NmsSupport.player(s, s.getTurnSeat());
                    if (current.isAlive())
                    {
                        s.setAsk(new NmsInterop.NmsAsk(NmsAskKind.PLAY, current.getSeat(),
                                askDeadline(true), NmsSupport.obj()));
                    }
                    else
                    {
                        s.getQueue().add(task(NmsTaskKind.NEXT_TURN, NmsSupport.obj()));
                        continue;
                    }
                }
                else if (s.getPhase() != null && recoverStall(s))
                {
                    // 停滞现场（队列空 + 非 PLAY 阶段 = 某条路径漏挂续链）：按阶段续跑，绝不冻结房间
                    continue;
                }
                return;
            }
            execute(s, t);
        }
        if (guard >= 500)
        {
            log.error("牛马杀引擎推进超过安全上限，roomId={}，强制终止", s.getRoomId());
            s.setFinished(true);
        }
    }

    /**
     * 停滞自愈：队列空且无待应答/待收集时，按当前阶段补挂确定性续链任务。
     * 返回 true=已补挂（由调用方 continue 续跑）；false=不可安全重入的阶段（如 SETTLE）。
     */
    private boolean recoverStall(NmsGameState s)
    {
        NmsPhase phase = s.getPhase();
        int seat = s.getTurnSeat();
        switch (phase)
        {
            case JUDGE, PREPARE -> {
                log.error("牛马杀流程停滞自愈：roomId={}, phase={}, turnSeat={}，重挂判定链", s.getRoomId(), phase, seat);
                NmsSupport.log(s, "system", "检测到流程停滞，自动恢复推进");
                audit(-1, "RECOVER", NmsSupport.obj().put("phase", phase.name()), true);
                s.getQueue().addFirst(task(NmsTaskKind.JUDGE_FLIP, NmsSupport.obj().put("seat", seat).put("index", 0)));
                return true;
            }
            case DRAW -> {
                log.error("牛马杀流程停滞自愈：roomId={}, phase=DRAW, turnSeat={}，续跑摸牌阶段", s.getRoomId(), seat);
                NmsSupport.log(s, "system", "检测到流程停滞，自动恢复推进");
                audit(-1, "RECOVER", NmsSupport.obj().put("phase", phase.name()), true);
                s.getQueue().addFirst(task(NmsTaskKind.DRAW_PHASE, NmsSupport.obj().put("seat", seat)));
                return true;
            }
            case DISCARD -> {
                log.error("牛马杀流程停滞自愈：roomId={}, phase=DISCARD, turnSeat={}，续跑弃牌阶段", s.getRoomId(), seat);
                NmsSupport.log(s, "system", "检测到流程停滞，自动恢复推进");
                audit(-1, "RECOVER", NmsSupport.obj().put("phase", phase.name()), true);
                s.getQueue().addFirst(task(NmsTaskKind.DISCARD_PHASE, NmsSupport.obj().put("seat", seat)));
                return true;
            }
            case END -> {
                log.error("牛马杀流程停滞自愈：roomId={}, phase=END, turnSeat={}，续跑回合交接", s.getRoomId(), seat);
                NmsSupport.log(s, "system", "检测到流程停滞，自动恢复推进");
                audit(-1, "RECOVER", NmsSupport.obj().put("phase", phase.name()), true);
                s.getQueue().addFirst(task(NmsTaskKind.NEXT_TURN, NmsSupport.obj()));
                return true;
            }
            case VOTE, PICK -> {
                log.error("牛马杀流程停滞自愈：roomId={}, phase={}, turnSeat={}，续跑回合交接", s.getRoomId(), phase, seat);
                NmsSupport.log(s, "system", "检测到流程停滞，自动恢复推进");
                audit(-1, "RECOVER", NmsSupport.obj().put("phase", phase.name()), true);
                s.getQueue().addFirst(task(NmsTaskKind.NEXT_TURN, NmsSupport.obj()));
                return true;
            }
            default -> {
                // SETTLE 等不可重入阶段（重跑轮次结算会重复扣生活成本/公司事件）：仅告警，交由服务层流局兜底
                log.error("牛马杀流程停滞且不可自动恢复：roomId={}, phase={}", s.getRoomId(), phase);
                return false;
            }
        }
    }

    /**
     * 停滞修复入口（服务层启动扫描/运维调用）：现场停滞时按阶段续跑并返回审计行，否则返回空列表。
     * 与公开入口同构（审计行由服务层落 game_nms_move）。
     */
    public List<NmsAudit> repair(NmsGameState s)
    {
        audit.clear();
        if (s.isFinished() || s.getAsk() != null || !s.getQueue().isEmpty()
                || (s.getCollect() != null && s.getCollect().getPending() != null
                && !s.getCollect().getPending().isEmpty()))
        {
            return List.of();
        }
        drain(s);
        return List.copyOf(audit);
    }

    /** 单任务分派执行 */
    private void execute(NmsGameState s, NmsInterop.NmsTask t)
    {
        NmsTaskKind kind = NmsTaskKind.valueOf(t.getKind());
        JsonNode ctx = t.getCtx();
        switch (kind)
        {
            case START_TURN -> doStartTurn(s, ctx);
            case JUDGE_FLIP -> doJudgeFlip(s, ctx);
            case RESUME_TURN_PHASE -> doResumeTurnPhase(s, ctx);
            case DRAW_PHASE -> doDrawPhase(s, ctx);
            case PLAY_PHASE -> doPlayPhase(s, ctx);
            case END_PLAY -> {
                NmsPlayerState p = NmsSupport.player(s, NmsSupport.ctxSeat(ctx, "seat", s.getTurnSeat()));
                if (p.isAlive())
                {
                    doEndPlay(s, p, ctx.path("auto").asBoolean());
                }
            }
            case DISCARD_PHASE -> {
                NmsPlayerState p = NmsSupport.player(s, NmsSupport.ctxSeat(ctx, "seat", s.getTurnSeat()));
                s.setPhase(NmsPhase.DISCARD);
                int overflow = p.getHand().size() - NmsSupport.handLimit(s, p);
                if (overflow > 0)
                {
                    ObjectNode needCtx = NmsSupport.obj().put("seat", p.getSeat()).put("need", overflow);
                    s.setAsk(new NmsInterop.NmsAsk(NmsAskKind.DISCARD, p.getSeat(), askDeadline(false), needCtx));
                }
                else
                {
                    s.getQueue().addFirst(task(NmsTaskKind.END_PHASE, NmsSupport.obj().put("seat", p.getSeat())));
                }
            }
            case END_PHASE -> doEndPhase(s, ctx);
            case NEXT_TURN -> doNextTurn(s);
            case ROUND_SETTLE -> doRoundSettle(s, ctx);
            case VOTE_RESOLVE -> doVoteResolve(s);
            case VOTE_RESOLVE2 -> doVoteResolve2(s, ctx);
            case RESOLVE_ATTACK -> doResolveAttack(s, ctx);
            case ARMOR_JUDGE -> {
                NmsPlayerState target = NmsSupport.player(s, NmsSupport.ctxSeat(ctx, "tgt", -1));
                NmsCard flip = NmsSupport.judgeFlip(s);
                NmsSupport.log(s, "action", NmsSupport.seatName(s, target.getSeat()) + " 【工位隔板】判定：" + showCard(flip));
                if (flip != null && flip.suit().isRed())
                {
                    NmsSupport.log(s, "system", "红色判定，伤害被防止");
                    return;
                }
                s.getQueue().addFirst(task(NmsTaskKind.ASK_DODGE, ctx));
            }
            case ASK_DODGE -> {
                int tgt = NmsSupport.ctxSeat(ctx, "tgt", -1);
                s.setAsk(new NmsInterop.NmsAsk(NmsAskKind.DODGE, tgt, askDeadline(false), ctx));
            }
            case HIT -> doHit(s, ctx);
            case DAMAGE -> {
                int tgt = NmsSupport.ctxSeat(ctx, "tgt", -1);
                NmsPlayerState target = NmsSupport.player(s, tgt);
                if (!target.isAlive())
                {
                    return;
                }
                if (target.hasArmor(NmsCardRegistry.MO_YU_HU_DUN) && !target.getHand().isEmpty())
                {
                    s.setAsk(new NmsInterop.NmsAsk(NmsAskKind.SHIELD, tgt, askDeadline(false), ctx));
                    return;
                }
                s.getQueue().addFirst(task(NmsTaskKind.APPLY_DAMAGE, ctx));
            }
            case APPLY_DAMAGE -> doApplyDamage(s, ctx);
            case DYING -> {
                int seat = NmsSupport.ctxSeat(ctx, "dying", -1);
                List<Integer> order = NmsSupport.aliveFrom(s, seat);
                s.setAsk(rescueAsk(s, new NmsInterop.NmsAsk(NmsAskKind.RESCUE, seat, 0L, ctx),
                        seat, order, 0));
            }
            case DEATH -> doDeath(s, NmsSupport.ctxSeat(ctx, "dying", -1),
                    NmsSupport.ctxSeat(ctx, "source", -1), NmsSupport.ctxStr(ctx, "reason", ""));
            case COUNTER_WINDOW -> {
                ObjectNode merged = (ObjectNode) ctx;
                ArrayNode holders = merged.putArray("holders");
                int src = NmsSupport.ctxSeat(ctx, "src", -1);
                for (NmsPlayerState p : NmsSupport.alivePlayers(s))
                {
                    if (p.getSeat() != src && NmsSupport.findHand(p,
                            card -> card.code().equals(NmsCardRegistry.YI_DU_BU_HUI)) != null)
                    {
                        holders.add(p.getSeat());
                    }
                }
                if (holders.isEmpty())
                {
                    s.getQueue().addFirst(task(NmsTaskKind.EXEC_INSTANT, stripWindow(merged)));
                    return;
                }
                s.setAsk(new NmsInterop.NmsAsk(NmsAskKind.COUNTER, holders.get(0).asInt(),
                        askDeadline(false), counterCtx(merged, 0)));
            }
            case EXEC_INSTANT -> doExecInstant(s, ctx);
            case AOE_STEP -> doAoeStep(s, ctx);
            case DUEL_ASK -> {
                s.setAsk(new NmsInterop.NmsAsk(NmsAskKind.DUEL, NmsSupport.ctxSeat(ctx, "whose", -1),
                        askDeadline(false), ctx));
            }
            case ALIGN_ASK -> {
                // whose 是符号名（"src"/"tgt"）而非座位号：必须翻译成实际座位，
                // 直接 ctxSeat(ctx,"whose") 会取到 -1 → 询问发给不存在的人 → 超时崩（2026-09-17 审计发现，
                // 导致【会议对齐】【加薪谈判】完全不可用）
                int alignSeat = "src".equals(NmsSupport.ctxStr(ctx, "whose", "tgt"))
                        ? NmsSupport.ctxSeat(ctx, "src", -1) : NmsSupport.ctxSeat(ctx, "tgt", -1);
                s.setAsk(new NmsInterop.NmsAsk(NmsAskKind.ALIGN_PICK, alignSeat, askDeadline(false), ctx));
            }
            case RESOLVE_ALIGN -> doResolveAlign(s, ctx);
            case BORROW_BLADE_ASK -> {
                s.setAsk(new NmsInterop.NmsAsk(NmsAskKind.BORROW_BLADE,
                        NmsSupport.ctxSeat(ctx, "tgt", -1), askDeadline(false), ctx));
            }
            case GAME_OVER -> doGameOver(s, NmsSupport.ctxStr(ctx, "result", ""),
                    NmsSupport.ctxStr(ctx, "camp", ""), NmsSupport.ctxStr(ctx, "reason", ""));
            default -> log.warn("牛马杀未知任务类型：{}", t.getKind());
        }
    }

    // ---- 阶段任务 ----

    private void doStartTurn(NmsGameState s, JsonNode ctx)
    {
        int seat = NmsSupport.ctxSeat(ctx, "seat", s.getTurnSeat());
        NmsPlayerState p = NmsSupport.player(s, seat);
        if (!p.isAlive())
        {
            // 直接改投下一个存活座位：不走 NEXT_TURN（整圈判定会把结算后的推进误判为新整圈）
            int next = NmsSupport.nextAlive(s, seat);
            if (next != seat)
            {
                s.getQueue().addFirst(task(NmsTaskKind.START_TURN, NmsSupport.obj().put("seat", next)));
            }
            else
            {
                s.getQueue().addFirst(task(NmsTaskKind.NEXT_TURN, NmsSupport.obj()));
            }
            return;
        }
        s.setTurnSeat(seat);
        s.setPhase(NmsPhase.PREPARE);
        p.setUpperUsed(0);
        p.setBuyDrawUsed(0);
        p.setAttackedThisTurn(false);
        p.setSkipPlay(false);
        p.setSkipDraw(false);
        p.setImmuneTargets(false);
        NmsSupport.log(s, "system", "—— " + NmsSupport.seatName(s, seat) + " 的回合（第 " + s.getRound() + " 轮）——");
        audit(seat, "TURN", NmsSupport.obj().put("round", s.getRound()), false);
        if (p.getJudgeArea().isEmpty())
        {
            s.getQueue().addFirst(task(NmsTaskKind.DRAW_PHASE, NmsSupport.obj().put("seat", seat)));
        }
        else
        {
            s.getQueue().addFirst(task(NmsTaskKind.JUDGE_FLIP,
                    NmsSupport.obj().put("seat", seat).put("index", 0)));
        }
    }

    private void doJudgeFlip(NmsGameState s, JsonNode ctx)
    {
        int seat = NmsSupport.ctxSeat(ctx, "seat", s.getTurnSeat());
        NmsPlayerState p = NmsSupport.player(s, seat);
        if (!p.isAlive())
        {
            s.getQueue().addFirst(task(NmsTaskKind.NEXT_TURN, NmsSupport.obj()));
            return;
        }
        s.setPhase(NmsPhase.JUDGE);
        int index = ctx.path("index").asInt(0);
        if (p.getJudgeArea().isEmpty() || index >= p.getJudgeArea().size())
        {
            s.getQueue().addFirst(task(NmsTaskKind.DRAW_PHASE, NmsSupport.obj().put("seat", seat)));
            return;
        }
        NmsCard card = p.getJudgeArea().remove(index);
        NmsSupport.log(s, "action", NmsSupport.seatName(s, seat) + " 判定" + NmsSupport.cardName(card.code()) + "：" + showCard(card));
        switch (card.code())
        {
            case NmsCardRegistry.TIAO_XIU -> {
                NmsSupport.discard(s, card);
                if (card.suit() != NmsSuit.HEART)
                {
                    p.setSkipPlay(true);
                    NmsSupport.log(s, "system", "非红桃，本回合跳过出牌阶段");
                }
                // 判定区下一张（删除后后续牌下标前移，index 保持不变）——
                // 漏挂此续链会让队列空转、整房冻结在 JUDGE 阶段（2026-09-17 生产事故）
                s.getQueue().addFirst(task(NmsTaskKind.JUDGE_FLIP,
                        NmsSupport.obj().put("seat", seat).put("index", index)));
            }
            case NmsCardRegistry.BO_HUI_SHEN_PI -> {
                NmsSupport.discard(s, card);
                if (card.suit() != NmsSuit.CLUB)
                {
                    p.setSkipDraw(true);
                    NmsSupport.log(s, "system", "非梅花，本回合跳过摸牌阶段");
                }
                s.getQueue().addFirst(task(NmsTaskKind.JUDGE_FLIP,
                        NmsSupport.obj().put("seat", seat).put("index", index)));
            }
            case NmsCardRegistry.BEI_GUO -> {
                // 无论结果转移至下家判定区（同张卡移动）
                int next = NmsSupport.nextAlive(s, seat);
                if (NmsSupport.isSpadeLow(card))
                {
                    NmsSupport.log(s, "damage", "背锅触发！" + NmsSupport.seatName(s, seat) + " 扣 2 点体力，背锅转移至 "
                            + NmsSupport.seatName(s, next));
                    NmsSupport.player(s, next).getJudgeArea().add(card);
                    s.getQueue().addFirst(task(NmsTaskKind.RESUME_TURN_PHASE,
                            NmsSupport.obj().put("seat", seat)));
                    s.getQueue().addFirst(damageTask(s, seat, 2, -1, "BEI_GUO", false));
                }
                else
                {
                    NmsSupport.log(s, "system", "背锅未触发，转移至 " + NmsSupport.seatName(s, next));
                    NmsSupport.player(s, next).getJudgeArea().add(card);
                    s.getQueue().addFirst(task(NmsTaskKind.JUDGE_FLIP,
                            NmsSupport.obj().put("seat", seat).put("index", index)));
                }
            }
            default -> {
                NmsSupport.discard(s, card);
                s.getQueue().addFirst(task(NmsTaskKind.JUDGE_FLIP,
                        NmsSupport.obj().put("seat", seat).put("index", index)));
            }
        }
    }

    /** 背锅伤害链结束后的回合恢复（死者已由死亡链推进回合，直接忽略） */
    private void doResumeTurnPhase(NmsGameState s, JsonNode ctx)
    {
        int seat = NmsSupport.ctxSeat(ctx, "seat", s.getTurnSeat());
        NmsPlayerState p = NmsSupport.player(s, seat);
        if (!p.isAlive() || seat != s.getTurnSeat())
        {
            return;
        }
        if (p.getJudgeArea().isEmpty())
        {
            s.getQueue().addFirst(task(NmsTaskKind.DRAW_PHASE, NmsSupport.obj().put("seat", seat)));
        }
        else
        {
            s.getQueue().addFirst(task(NmsTaskKind.JUDGE_FLIP,
                    NmsSupport.obj().put("seat", seat).put("index", 0)));
        }
    }

    private void doDrawPhase(NmsGameState s, JsonNode ctx)
    {
        int seat = NmsSupport.ctxSeat(ctx, "seat", s.getTurnSeat());
        NmsPlayerState p = NmsSupport.player(s, seat);
        if (!p.isAlive())
        {
            s.getQueue().addFirst(task(NmsTaskKind.NEXT_TURN, NmsSupport.obj()));
            return;
        }
        s.setPhase(NmsPhase.DRAW);
        if (p.isDrawSealed())
        {
            p.setDrawSealed(false);
            NmsSupport.log(s, "system", NmsSupport.seatName(s, seat) + " 被【竞业协议】封锁，跳过摸牌阶段");
            s.getQueue().addFirst(task(NmsTaskKind.PLAY_PHASE, NmsSupport.obj().put("seat", seat)));
            return;
        }
        if (p.isSkipDraw())
        {
            NmsSupport.log(s, "system", NmsSupport.seatName(s, seat) + " 跳过摸牌阶段（驳回审批）");
            s.getQueue().addFirst(task(NmsTaskKind.PLAY_PHASE, NmsSupport.obj().put("seat", seat)));
            return;
        }
        int count = 2 + (p.hasSkill(NmsSkillRegistry.JUAN_WANG) ? 1 : 0);
        NmsSupport.draw(s, p, count, "摸牌阶段");
        s.getQueue().addFirst(task(NmsTaskKind.PLAY_PHASE, NmsSupport.obj().put("seat", seat)));
    }

    private void doPlayPhase(NmsGameState s, JsonNode ctx)
    {
        int seat = NmsSupport.ctxSeat(ctx, "seat", s.getTurnSeat());
        NmsPlayerState p = NmsSupport.player(s, seat);
        if (!p.isAlive())
        {
            s.getQueue().addFirst(task(NmsTaskKind.NEXT_TURN, NmsSupport.obj()));
            return;
        }
        if (p.isSkipPlay())
        {
            NmsSupport.log(s, "system", NmsSupport.seatName(s, seat) + " 跳过出牌阶段（调休/带薪拉屎）");
            s.getQueue().addFirst(task(NmsTaskKind.DISCARD_PHASE, NmsSupport.obj().put("seat", seat)));
            return;
        }
        s.setPhase(NmsPhase.PLAY);
        s.setAsk(new NmsInterop.NmsAsk(NmsAskKind.PLAY, seat, askDeadline(true), NmsSupport.obj()));
    }

    private void doEndPhase(NmsGameState s, JsonNode ctx)
    {
        int seat = NmsSupport.ctxSeat(ctx, "seat", s.getTurnSeat());
        NmsPlayerState p = NmsSupport.player(s, seat);
        p.setForbidAttack(false);
        s.setPhase(NmsPhase.END);
        if (p.isAlive() && p.hasSkill(NmsSkillRegistry.MO_YU_SHENG_SHOU) && !p.isAttackedThisTurn())
        {
            NmsSupport.draw(s, p, 1, "摸鱼圣手");
        }
        s.getQueue().addFirst(task(NmsTaskKind.NEXT_TURN, NmsSupport.obj()));
    }

    private void doNextTurn(NmsGameState s)
    {
        int next = NmsSupport.nextAlive(s, s.getTurnSeat());
        if (next == s.getRoundStartSeat() && next != s.getTurnSeat())
        {
            // 整圈完成 → 先轮次结算再开新回合（顺序不可颠倒：结算可能触发投票/濒死，
            // 新回合 START_TURN 必须垫在结算之后，否则结算滞后一整圈且圈首玩家会一轮双动）
            s.getQueue().add(task(NmsTaskKind.ROUND_SETTLE, NmsSupport.obj().put("finishedRound", s.getRound())));
            s.getQueue().add(task(NmsTaskKind.START_TURN, NmsSupport.obj().put("seat", next)));
            return;
        }
        // 单人存活时 next==turnSeat：胜负检查早已结束对局，此处兜底直接续回合
        s.getQueue().addFirst(task(NmsTaskKind.START_TURN, NmsSupport.obj().put("seat", next)));
    }

    private void doRoundSettle(NmsGameState s, JsonNode ctx)
    {
        int finishedRound = NmsSupport.ctxSeat(ctx, "finishedRound", s.getRound());
        // 轮次推进：结算即视为进入下一轮（后续回合日志/轮次触发点都以新值计）
        s.setRound(finishedRound + 1);
        NmsSupport.log(s, "system", "—— 第 " + finishedRound + " 轮结束，进入轮次结算 ——");
        s.setPhase(NmsPhase.SETTLE);
        audit(-1, "ROUND", NmsSupport.obj().put("round", finishedRound), false);
        // 0. 轮级技能次数重置（"每轮 1 次"的技能在整圈结算时刷新）
        for (NmsPlayerState p : s.getPlayers())
        {
            p.getSkills().forEach(skill -> skill.setUsedThisRound(0));
        }
        // 1. 公司事件
        var event = NmsCompanyEventRegistry.roll(s.getRandom());
        s.setCompanyEvent(event.code());
        s.setCompanyEventRound(finishedRound + 1);
        applyCompanyEvent(s, event);
        if (s.isFinished())
        {
            return;
        }
        // 2. 生活成本：每位存活员工扣 500（300 入公账、200 回银行）；存款不足以 1 点体力冲抵
        List<NmsInterop.NmsTask> dyingTasks = new ArrayList<>();
        for (NmsPlayerState p : NmsSupport.alivePlayers(s))
        {
            if (p.isBoss())
            {
                continue;
            }
            if (p.getMoney() >= config.lifeCost())
            {
                NmsSupport.changeMoney(s, p, -config.lifeCost(), "生活成本");
                NmsSupport.changeCompany(s, config.lifeCostToCompany(), "生活成本入账");
            }
            else
            {
                int cash = Math.max(0, p.getMoney());
                NmsSupport.changeMoney(s, p, -cash, "生活成本");
                NmsSupport.changeCompany(s, Math.min(config.lifeCostToCompany(), cash), "生活成本入账");
                if (p.getHp() > 1)
                {
                    p.setHp(p.getHp() - 1);
                    NmsSupport.log(s, "damage", NmsSupport.seatName(s, p.getSeat()) + " 存款不足，以 1 点体力冲抵生活成本");
                }
                else
                {
                    p.setHp(0);
                    NmsSupport.log(s, "damage", NmsSupport.seatName(s, p.getSeat()) + " 体力耗尽，进入濒死");
                    dyingTasks.add(dyingTask(s, p.getSeat(), -1, "LIFE_COST"));
                }
            }
            if (p.getMoney() < 0)
            {
                p.setInDebt(true);
                NmsSupport.log(s, "money", NmsSupport.seatName(s, p.getSeat()) + " 进入严重负债（出牌阶段结束前需补齐）");
            }
        }
        // 濒死链压到队首（须先于新回合 START_TURN 结算，倒序 addFirst 保持座次）
        for (int i = dyingTasks.size() - 1; i >= 0; i--)
        {
            s.getQueue().addFirst(dyingTasks.get(i));
        }
        checkBossBankrupt(s);
        if (s.isFinished())
        {
            return;
        }
        // 3. 高级常驻卡（第 4 轮整圈结束）
        if (finishedRound == 4 && NmsSupport.alivePlayers(s).size() > 1)
        {
            offerSkillPicks(s, NmsSkillRegistry.ADVANCED, "高级常驻卡 2 选 1");
            return;
        }
        // 4. 绩效暗投（第 3、6 轮）
        if ((finishedRound == 3 || finishedRound == 6) && !s.getVotedRounds().contains(finishedRound)
                && NmsSupport.alivePlayers(s).size() > 1)
        {
            s.getVotedRounds().add(finishedRound);
            startVote(s, finishedRound);
            return;
        }
        // 队列已垫新回合 START_TURN（doNextTurn 整圈入队），此处直接续跑即可
    }

    /** 绩效暗投收集（全员存活玩家；机器人立即提交） */
    private void startVote(NmsGameState s, int round)
    {
        NmsSupport.log(s, "system", "第 " + round + " 轮绩效考核：全员暗投开始（每人投一名其他玩家，超时视为弃权）");
        s.setPhase(NmsPhase.VOTE);
        NmsInterop.NmsCollect collect = new NmsInterop.NmsCollect();
        collect.setKind("VOTE");
        collect.setDeadline(askDeadline(false));
        collect.setCtx(NmsSupport.obj().put("round", round));
        List<Integer> aliveSeats = NmsSupport.alivePlayers(s).stream()
                .map(NmsPlayerState::getSeat).toList();
        for (NmsPlayerState p : NmsSupport.alivePlayers(s))
        {
            collect.getPending().add(p.getSeat());
            if (p.isBot())
            {
                List<Integer> candidates = aliveSeats.stream().filter(seat -> seat != p.getSeat()).toList();
                if (!candidates.isEmpty())
                {
                    NmsPlayerState boss = NmsSupport.player(s, s.getBossSeat());
                    int pick = boss.isAlive() && boss.getSeat() != p.getSeat() && s.getRandom().nextBoolean()
                            ? boss.getSeat()
                            : candidates.get(s.getRandom().nextInt(candidates.size()));
                    collect.getReplies().put(p.getSeat(), NmsSupport.obj().put("target", pick));
                    collect.getPending().remove((Integer) p.getSeat());
                }
                else
                {
                    collect.getReplies().put(p.getSeat(), NmsSupport.obj().put("abstain", true));
                    collect.getPending().remove((Integer) p.getSeat());
                }
            }
        }
        s.setCollect(collect);
        // 全员机器人时预填即完成（收集结束 → 队列中 VOTE_RESOLVE 续跑）
        if (collect.getPending().isEmpty())
        {
            doVoteResolve(s);
        }
    }

    private void doVoteResolve(NmsGameState s)
    {
        NmsInterop.NmsCollect collect = s.getCollect();
        if (collect == null || !"VOTE".equals(collect.getKind()))
        {
            // 收集已不在（重复触发/异常现场）：队列自会续跑新回合 START_TURN
            return;
        }
        s.setCollect(null);
        int round = collect.getCtx().path("round").asInt();
        int amount = s.isVoteBonus() ? NmsSupport.VOTE_BONUS * 2 : NmsSupport.VOTE_BONUS;
        s.setVoteBonus(false);
        Map<Integer, Integer> counts = new HashMap<>();
        for (Map.Entry<Integer, JsonNode> entry : collect.getReplies().entrySet())
        {
            if (!entry.getValue().path("abstain").asBoolean(false))
            {
                counts.merge(entry.getValue().path("target").asInt(), 1, Integer::sum);
            }
        }
        if (counts.isEmpty())
        {
            NmsSupport.log(s, "system", "绩效投票全员弃权，本轮无人奖惩");
            return;
        }
        int max = counts.values().stream().mapToInt(Integer::intValue).max().orElse(0);
        int min = counts.values().stream().mapToInt(Integer::intValue).min().orElse(0);
        List<Integer> high = counts.entrySet().stream().filter(e -> e.getValue() == max)
                .map(Map.Entry::getKey).sorted().toList();
        List<Integer> low = counts.entrySet().stream().filter(e -> e.getValue() == min)
                .map(Map.Entry::getKey).sorted().toList();
        counts.entrySet().stream().sorted(Map.Entry.comparingByKey())
                .forEach(e -> NmsSupport.log(s, "system", NmsSupport.seatName(s, e.getKey()) + " 获得 " + e.getValue() + " 票"));
        ObjectNode merged = NmsSupport.obj().put("round", round).put("amount", amount);
        ArrayNode highArr = merged.putArray("highTied");
        high.forEach(highArr::add);
        ArrayNode lowArr = merged.putArray("lowTied");
        low.forEach(lowArr::add);
        if (high.size() > 1 || low.size() > 1)
        {
            // 平票老板裁决（老板出局则随机）
            NmsPlayerState boss = NmsSupport.player(s, s.getBossSeat());
            if (boss.isAlive())
            {
                merged.put("stage", high.size() > 1 ? "high" : "low");
                s.setAsk(new NmsInterop.NmsAsk(NmsAskKind.BOSS_TIE, s.getBossSeat(), askDeadline(false), merged));
                return;
            }
            if (high.size() > 1)
            {
                merged.put("highSeat", high.get(s.getRandom().nextInt(high.size())));
            }
            if (low.size() > 1)
            {
                merged.put("lowSeat", low.get(s.getRandom().nextInt(low.size())));
            }
        }
        else
        {
            merged.put("highSeat", high.get(0));
            merged.put("lowSeat", low.get(0));
        }
        s.getQueue().addFirst(task(NmsTaskKind.VOTE_RESOLVE2, merged));
    }

    private void doVoteResolve2(NmsGameState s, JsonNode ctx)
    {
        int amount = ctx.path("amount").asInt(NmsSupport.VOTE_BONUS);
        if (ctx.has("highSeat"))
        {
            int seat = ctx.path("highSeat").asInt();
            // 奖金由公账支付（公账不足发到空）——2026-09-17 平衡性修复：原实现只加钱不扣公账=凭空印钱
            int bonus = Math.min(amount, Math.max(0, s.getCompanyMoney()));
            if (bonus > 0)
            {
                NmsSupport.changeCompany(s, -bonus, "绩效奖金");
                NmsSupport.changeMoney(s, NmsSupport.player(s, seat), bonus, "绩效奖金");
            }
            NmsSupport.log(s, "money", NmsSupport.seatName(s, seat) + " 荣获最佳员工，奖金 " + bonus + " 元（公账支付）");
        }
        if (ctx.has("lowSeat"))
        {
            int seat = ctx.path("lowSeat").asInt();
            NmsPlayerState loser = NmsSupport.player(s, seat);
            int pay = Math.min(amount, Math.max(0, loser.getMoney()));
            NmsSupport.changeMoney(s, loser, -pay, "绩效背锅");
            NmsSupport.changeCompany(s, pay, "绩效背锅入账");
            NmsSupport.log(s, "money", NmsSupport.seatName(s, seat) + " 绩效背锅，扣 " + pay + " 元转入公账");
            checkBossBankrupt(s);
        }
        // 老板追加罚款询问（公账 ≥3000）
        NmsPlayerState boss = NmsSupport.player(s, s.getBossSeat());
        if (boss.isAlive() && s.getCompanyMoney() >= NmsSupport.BOSS_FINE_THRESHOLD && !s.isFinished())
        {
            s.setAsk(new NmsInterop.NmsAsk(NmsAskKind.BOSS_FINE, s.getBossSeat(), askDeadline(false),
                    NmsSupport.obj().put("fine", 1000)));
            return;
        }
        // 队列已垫新回合 START_TURN（整圈结算入队），直接续跑
    }

    // ---- 攻击/伤害/死亡链 ----

    private NmsInterop.NmsTask attackTask(NmsGameState s, int src, int tgt, long uid, boolean free, int depth)
    {
        ObjectNode ctx = NmsSupport.obj().put("src", src).put("tgt", tgt).put("uid", uid)
                .put("free", free).put("depth", depth);
        return task(NmsTaskKind.RESOLVE_ATTACK, ctx);
    }

    private NmsInterop.NmsTask damageTask(NmsGameState s, int tgt, int amount, int source, String reason,
            boolean noRetaliate)
    {
        ObjectNode ctx = NmsSupport.obj().put("tgt", tgt).put("amount", amount).put("source", source)
                .put("reason", reason).put("noRetaliate", noRetaliate);
        return task(NmsTaskKind.DAMAGE, ctx);
    }

    private NmsInterop.NmsTask dyingTask(NmsGameState s, int seat, int source, String reason)
    {
        ObjectNode ctx = NmsSupport.obj().put("dying", seat).put("source", source).put("reason", reason);
        return task(NmsTaskKind.DYING, ctx);
    }

    private NmsInterop.NmsTask bankruptDeath(NmsGameState s, int seat)
    {
        ObjectNode ctx = NmsSupport.obj().put("dying", seat).put("source", -1).put("reason", "DEBT");
        return task(NmsTaskKind.DEATH, ctx);
    }

    private void doResolveAttack(NmsGameState s, JsonNode ctx)
    {
        int src = NmsSupport.ctxSeat(ctx, "src", -1);
        int tgt = NmsSupport.ctxSeat(ctx, "tgt", -1);
        long uid = NmsSupport.ctxLong(ctx, "uid", 0);
        NmsPlayerState target = NmsSupport.player(s, tgt);
        NmsPlayerState source = NmsSupport.player(s, src);
        if (!target.isAlive() || !source.isAlive())
        {
            return;
        }
        if (target.isImmuneTargets())
        {
            NmsSupport.log(s, "system", NmsSupport.seatName(s, tgt) + " 处于免疫状态（带薪拉屎），攻击无效");
            return;
        }
        // 离职证明：黑桃攻击无效
        if (target.hasArmor(NmsCardRegistry.LI_ZHI_ZHENG_MING) && uid > 0)
        {
            NmsCard attackCard = findInDiscard(s, uid);
            if (attackCard != null && attackCard.suit() == NmsSuit.SPADE)
            {
                NmsSupport.log(s, "system", NmsSupport.seatName(s, tgt) + " 的【离职证明】令黑桃攻击失效");
                return;
            }
        }
        // 工位隔板（企业微信无视防具）
        if (target.hasArmor(NmsCardRegistry.GONG_WEI_GE_BAN) && !source.hasWeapon(NmsCardRegistry.QIYE_WEI_XIN))
        {
            s.getQueue().addFirst(task(NmsTaskKind.ARMOR_JUDGE, ctx));
            return;
        }
        s.getQueue().addFirst(task(NmsTaskKind.ASK_DODGE, ctx));
    }

    /** 被抵消后的攻击方武器/技能联动（钉钉/铁腕管理/OKR/KPI） */
    private void onDodged(NmsGameState s, JsonNode ctx, NmsPlayerState target)
    {
        int src = NmsSupport.ctxSeat(ctx, "src", -1);
        // 今晚加班（AOE）：无论后续是否追问（PIERCE/OKR），先垫好剩余受害者的续链
        if (ctx.has("others"))
        {
            s.getQueue().addFirst(task(NmsTaskKind.AOE_STEP, ctx));
        }
        NmsPlayerState source = NmsSupport.player(s, src);
        if (!source.isAlive())
        {
            return;
        }
        int depth = ctx.path("depth").asInt(1);
        // 钉钉：被抵消时目标额外弃 1 张手牌
        if (source.hasWeapon(NmsCardRegistry.DING_DING) && !target.getHand().isEmpty())
        {
            NmsCard lost = NmsSupport.discardRandomHand(s, target);
            NmsSupport.log(s, "action", NmsSupport.seatName(s, target.getSeat()) + " 被【钉钉】强制额外弃置 "
                    + (lost == null ? "0" : "1") + " 张手牌");
        }
        // KPI：被抵消时拆目标 1 张牌
        if (source.hasWeapon(NmsCardRegistry.KPI))
        {
            NmsCard lost = NmsSupport.discardRandomHand(s, target);
            if (lost == null)
            {
                NmsCard equip = randomEquip(s, target);
                if (equip != null)
                {
                    NmsSupport.setEquip(target, slotOf(target, equip), null);
                    NmsSupport.discard(s, equip);
                }
            }
            NmsSupport.log(s, "action", NmsSupport.seatName(s, target.getSeat()) + " 被【KPI】拆掉 1 张牌");
        }
        // 铁腕管理：老板可弃 1 张手牌令攻击生效
        if (source.hasSkill(NmsSkillRegistry.TIE_WAN) && skillBudgetLeft(s, source, NmsSkillRegistry.TIE_WAN)
                && !source.getHand().isEmpty())
        {
            s.setAsk(new NmsInterop.NmsAsk(NmsAskKind.PIERCE, src, askDeadline(false), ctx));
            return;
        }
        // OKR：追加上强度
        if (depth < MAX_CHAIN_DEPTH && source.hasWeapon(NmsCardRegistry.OKR)
                && NmsSupport.findHand(source, card -> card.code().equals(NmsCardRegistry.SHANG_QIANG)) != null)
        {
            s.setAsk(new NmsInterop.NmsAsk(NmsAskKind.OKR_CHAIN, src, askDeadline(false), ctx));
        }
    }

    /**
     * DODGE 询问消费后的攻击续链：AOE（今晚加班）先垫剩余受害者再压本次命中，
     * 普通攻击仅入队 HIT。两条路径都保证 HIT 先于 AOE_STEP 结算。
     */
    private void queueHitAndAoe(NmsGameState s, JsonNode ctx, boolean hit)
    {
        if (ctx.has("others"))
        {
            s.getQueue().addFirst(task(NmsTaskKind.AOE_STEP, ctx));
        }
        if (hit)
        {
            s.getQueue().addFirst(task(NmsTaskKind.HIT, ctx));
        }
    }

    private void doHit(NmsGameState s, JsonNode ctx)
    {
        int src = NmsSupport.ctxSeat(ctx, "src", -1);
        int tgt = NmsSupport.ctxSeat(ctx, "tgt", -1);
        // 兼容修复前的旧快照：【今晚加班】询问未携带 tgt —— 按 others/aoeIdx 回推被询问者
        if (tgt < 0)
        {
            JsonNode others = ctx.path("others");
            int aoeIdx = ctx.path("aoeIdx").asInt(0);
            if (others.isArray() && aoeIdx > 0 && aoeIdx <= others.size())
            {
                tgt = others.get(aoeIdx - 1).asInt();
            }
        }
        if (src < 0 || src >= s.getPlayerMode() || tgt < 0 || tgt >= s.getPlayerMode())
        {
            // 缺目标属于异常现场（旧快照/未知路径）：记日志跳过，绝不让整条动作路径回滚卡死房间
            log.warn("牛马杀攻击结算缺少合法目标，跳过：roomId={}, src={}, tgt={}", s.getRoomId(), src, tgt);
            NmsSupport.log(s, "system", "一次攻击因缺少合法目标被跳过");
            return;
        }
        NmsPlayerState source = NmsSupport.player(s, src);
        NmsPlayerState target = NmsSupport.player(s, tgt);
        if (!target.isAlive() || !source.isAlive())
        {
            return;
        }
        NmsSupport.log(s, "damage", NmsSupport.seatName(s, src) + " 的攻击命中 " + NmsSupport.seatName(s, tgt));
        // 飞书：命中双方各摸 1
        if (source.hasWeapon(NmsCardRegistry.FEI_SHU))
        {
            NmsSupport.draw(s, source, 1, "飞书");
            NmsSupport.draw(s, target, 1, "飞书");
        }
        // 996：命中回 1 血
        if (source.hasWeapon(NmsCardRegistry.JIU_9_6) && source.getHp() < source.getMaxHp())
        {
            source.setHp(source.getHp() + 1);
            NmsSupport.log(s, "heal", NmsSupport.seatName(s, src) + " 【996】回复 1 点体力");
        }
        // 周报：目标 1 张随机手牌置牌堆顶
        if (source.hasWeapon(NmsCardRegistry.ZHOU_BAO) && !target.getHand().isEmpty())
        {
            NmsCard card = target.getHand().remove(s.getRandom().nextInt(target.getHand().size()));
            s.getDrawPile().add(card);
            NmsSupport.log(s, "action", NmsSupport.seatName(s, tgt) + " 被【周报】将 1 张手牌压回牌堆顶");
        }
        // 竞业协议：封锁目标下轮摸牌
        if (source.hasWeapon(NmsCardRegistry.JING_YE_XIE_YI))
        {
            target.setDrawSealed(true);
            NmsSupport.log(s, "action", NmsSupport.seatName(s, tgt) + " 被【竞业协议】封锁摸牌");
        }
        s.getQueue().addFirst(damageTask(s, tgt, 1, src, "ATTACK", false));
    }

    private void doApplyDamage(NmsGameState s, JsonNode ctx)
    {
        int tgt = NmsSupport.ctxSeat(ctx, "tgt", -1);
        NmsPlayerState target = NmsSupport.player(s, tgt);
        if (!target.isAlive())
        {
            return;
        }
        int amount = ctx.path("amount").asInt(1);
        int source = NmsSupport.ctxSeat(ctx, "source", -1);
        String reason = NmsSupport.ctxStr(ctx, "reason", "");
        target.setHp(target.getHp() - amount);
        NmsSupport.log(s, "damage", NmsSupport.seatName(s, tgt) + " 受到 " + amount + " 点伤害（" + reasonLabel(reason) + "）");
        audit(tgt, "DAMAGED", NmsSupport.obj().put("amount", amount).put("source", source), false);
        if (target.getHp() <= 0)
        {
            // 濒死优先于反击
            s.getQueue().addFirst(dyingTask(s, tgt, source, reason));
            return;
        }
        // 甩锅高手反击（反击伤害不再触发反击，防死循环）
        boolean noRetaliate = ctx.path("noRetaliate").asBoolean(false);
        if (!noRetaliate && source >= 0 && source != tgt && NmsSupport.player(s, source).isAlive()
                && target.hasSkill(NmsSkillRegistry.SHUAI_GUO_GAO_SHOU)
                && skillBudgetLeft(s, target, NmsSkillRegistry.SHUAI_GUO_GAO_SHOU)
                && !target.getHand().isEmpty())
        {
            s.setAsk(new NmsInterop.NmsAsk(NmsAskKind.RETALIATE, tgt, askDeadline(false), ctx));
        }
    }

    private NmsInterop.NmsAsk rescueAsk(NmsGameState s, NmsInterop.NmsAsk from, int dyingSeat,
            List<Integer> order, int idx)
    {
        // 传递伤害来源与死因（死亡奖惩/胜负依赖），缺省 -1/空
        ObjectNode ctx = NmsSupport.obj().put("dying", dyingSeat)
                .put("source", NmsSupport.ctxSeat(from.getCtx(), "source", -1))
                .put("reason", NmsSupport.ctxStr(from.getCtx(), "reason", ""))
                .put("idx", idx);
        ArrayNode arr = ctx.putArray("order");
        order.forEach(arr::add);
        return new NmsInterop.NmsAsk(NmsAskKind.RESCUE, order.get(idx), askDeadline(false), ctx);
    }

    private void doDeath(NmsGameState s, int seat, int source, String reason)
    {
        NmsPlayerState p = NmsSupport.player(s, seat);
        if (!p.isAlive())
        {
            if (!checkWin(s) && seat == s.getTurnSeat())
            {
                s.getQueue().addFirst(task(NmsTaskKind.NEXT_TURN, NmsSupport.obj()));
            }
            return;
        }
        p.setAlive(false);
        p.setHp(0);
        p.setDeathReason(reason);
        p.setKillerSeat(source >= 0 && source != seat ? source : null);
        s.getDeathOrder().add(seat);
        NmsSupport.log(s, "death", NmsSupport.seatName(s, seat) + " 出局，身份是【" + NmsSupport.roleName(p.getRole()) + "】"
                + ("DEBT".equals(reason) ? "（破产离职）" : "（猝死离场）"));
        audit(seat, "DIE", NmsSupport.obj().put("role", p.getRole().name())
                .put("source", source).put("reason", reason), false);
        // 遗牌入弃牌堆
        List<NmsCard> remains = new ArrayList<>(p.getHand());
        p.getHand().clear();
        for (NmsCard equip : new NmsCard[]{p.getWeapon(), p.getArmor(), p.getHorseDef(), p.getHorseAtk()})
        {
            if (equip != null)
            {
                remains.add(equip);
            }
        }
        p.setWeapon(null);
        p.setArmor(null);
        p.setHorseDef(null);
        p.setHorseAtk(null);
        remains.addAll(p.getJudgeArea());
        p.getJudgeArea().clear();
        remains.forEach(card -> NmsSupport.discard(s, card));
        // 击杀奖惩
        if (source >= 0 && source != seat && NmsSupport.player(s, source).isAlive())
        {
            NmsPlayerState killer = NmsSupport.player(s, source);
            switch (p.getRole())
            {
                case SLAVE_WORKER -> {
                    NmsSupport.draw(s, killer, 2, "击杀牛马奖励");
                    int bonus = Math.min(1000, Math.max(0, s.getCompanyMoney()));
                    if (bonus > 0)
                    {
                        NmsSupport.changeCompany(s, -bonus, "击杀牛马悬赏");
                        NmsSupport.changeMoney(s, killer, bonus, "击杀牛马悬赏");
                    }
                    NmsSupport.log(s, "money", NmsSupport.seatName(s, source) + " 击杀牛马，摸 2 张并获悬赏 " + bonus + " 元");
                }
                case SPY -> {
                    NmsSupport.draw(s, killer, 3, "击杀间谍奖励");
                    int bonus = Math.min(2000, Math.max(0, s.getCompanyMoney()));
                    if (bonus > 0)
                    {
                        NmsSupport.changeCompany(s, -bonus, "击杀间谍悬赏");
                        NmsSupport.changeMoney(s, killer, bonus, "击杀间谍悬赏");
                    }
                    NmsSupport.log(s, "money", NmsSupport.seatName(s, source) + " 击杀商业间谍，摸 3 张并获悬赏 " + bonus + " 元");
                }
                case LOYAL_STAFF -> {
                    if (killer.isBoss())
                    {
                        // 老板误杀忠臣：清空手牌与装备 + 禁止上强度
                        List<NmsCard> hand = new ArrayList<>(killer.getHand());
                        killer.getHand().clear();
                        hand.forEach(card -> NmsSupport.discard(s, card));
                        NmsCard equip;
                        while ((equip = firstEquip(killer)) != null)
                        {
                            NmsSupport.setEquip(killer, slotOf(killer, equip), null);
                            NmsSupport.discard(s, equip);
                        }
                        killer.setForbidAttack(true);
                        NmsSupport.log(s, "system", "老板误杀忠实员工，劳动纠纷：手牌与装备全部弃置，暂时禁止上强度");
                    }
                    else
                    {
                        NmsSupport.log(s, "system", "击杀忠实员工无奖励");
                    }
                }
                default -> {
                }
            }
        }
        // 出局触发：间谍被动 / 优化名单 / 双面间谍（仅员工出局时）
        if (p.getRole().isStaff())
        {
            NmsPlayerState spy = s.getPlayers().stream()
                    .filter(x -> x.isAlive() && x.getRole() == NmsRole.SPY).findFirst().orElse(null);
            if (spy != null && spy.getSeat() != seat)
            {
                NmsSupport.changeMoney(s, spy, 500, "间谍左右逢源");
                NmsSupport.draw(s, spy, 1, "左右逢源");
            }
            NmsPlayerState boss = NmsSupport.player(s, s.getBossSeat());
            if (boss.isAlive() && boss.getSeat() != seat && boss.hasSkill(NmsSkillRegistry.YOU_HUA)
                    && skillBudgetLeft(s, boss, NmsSkillRegistry.YOU_HUA))
            {
                useSkillOnce(s, boss, NmsSkillRegistry.YOU_HUA);
                NmsSupport.draw(s, boss, 2, "优化名单");
            }
            for (NmsPlayerState other : NmsSupport.alivePlayers(s))
            {
                if (other.getSeat() != seat && other.hasSkill(NmsSkillRegistry.SHUANG_MIAN))
                {
                    NmsSupport.draw(s, other, 1, "双面间谍");
                }
            }
        }
        // 圆环起点修正
        if (seat == s.getRoundStartSeat())
        {
            s.setRoundStartSeat(NmsSupport.nextAlive(s, seat));
        }
        // 回合推进：仅当前回合玩家在回合内死亡时推进；轮次结算期（SETTLE）的死亡由
        // 队列中已垫好的新回合 START_TURN 接管，再推 NEXT_TURN 会误判成新整圈。
        // 用队尾入队：让 AOE 续链等已垫任务先结算，回合交接排在其后。
        if (!checkWin(s) && seat == s.getTurnSeat() && s.getPhase() != NmsPhase.SETTLE)
        {
            s.getQueue().add(task(NmsTaskKind.NEXT_TURN, NmsSupport.obj()));
        }
    }

    // ---- 锦囊执行 ----

    private ObjectNode counterCtx(JsonNode base, int idx)
    {
        return ((ObjectNode) base.deepCopy()).put("idx", idx);
    }

    private ObjectNode stripWindow(JsonNode ctx)
    {
        ObjectNode merged = (ObjectNode) ctx.deepCopy();
        merged.remove("holders");
        merged.remove("idx");
        return merged;
    }

    /** 及时锦囊反制窗口（通过后才入队执行） */
    private void counterWindow(NmsGameState s, ObjectNode payload)
    {
        s.getQueue().addFirst(task(NmsTaskKind.COUNTER_WINDOW, payload));
    }

    private void doExecInstant(NmsGameState s, JsonNode ctx)
    {
        String code = NmsSupport.ctxStr(ctx, "code", "");
        int src = NmsSupport.ctxSeat(ctx, "src", -1);
        switch (code)
        {
            case NmsCardRegistry.HUA_DA_BING -> NmsSupport.draw(s, NmsSupport.player(s, src), 2, "画大饼");
            case NmsCardRegistry.GONG_ZUO_BU_BAO_HE -> {
                for (JsonNode seatNode : ctx.path("others"))
                {
                    NmsPlayerState p = NmsSupport.player(s, seatNode.asInt());
                    if (p.isAlive())
                    {
                        NmsSupport.draw(s, p, 1, "工作不饱和");
                    }
                }
            }
            case NmsCardRegistry.JIN_WAN_JIA_BAN -> s.getQueue().addFirst(task(NmsTaskKind.AOE_STEP, ctx));
            case NmsCardRegistry.CHU_LAI_DAN_TIAO -> s.getQueue().addFirst(task(NmsTaskKind.DUEL_ASK,
                    NmsSupport.obj().put("src", src).put("tgt", NmsSupport.ctxSeat(ctx, "tgt", -1))
                            .put("whose", src)));
            case NmsCardRegistry.QIANG_GONG -> doSteal(s, ctx);
            case NmsCardRegistry.SHUAI_GUO -> doTrash(s, ctx);
            case NmsCardRegistry.JIE_DAO_SHA_REN ->
                    s.getQueue().addFirst(task(NmsTaskKind.BORROW_BLADE_ASK, ctx));
            case NmsCardRegistry.HUI_YI_DUI_QI, NmsSkillRegistry.JIA_XIN ->
                    s.getQueue().addFirst(task(NmsTaskKind.ALIGN_ASK, ctx));
            default -> log.warn("牛马杀未知锦囊执行：{}", code);
        }
    }

    private void doSteal(NmsGameState s, JsonNode ctx)
    {
        int src = NmsSupport.ctxSeat(ctx, "src", -1);
        int tgt = NmsSupport.ctxSeat(ctx, "tgt", -1);
        NmsPlayerState source = NmsSupport.player(s, src);
        NmsPlayerState target = NmsSupport.player(s, tgt);
        String slot = NmsSupport.ctxStr(ctx, "slot", "");
        NmsCard equip = slot.isBlank() ? null : NmsSupport.takeEquip(target, slot);
        if (equip != null)
        {
            NmsSupport.setEquip(target, slot, null);
            NmsCard replaced = NmsSupport.takeEquip(source, slot);
            if (replaced != null)
            {
                NmsSupport.discard(s, replaced);
            }
            NmsSupport.setEquip(source, slot, equip);
            NmsSupport.log(s, "action", NmsSupport.seatName(s, src) + " 抢走了 " + NmsSupport.seatName(s, tgt) + " 的装备" + NmsSupport.cardName(equip.code()));
            return;
        }
        NmsCard card = NmsSupport.takeRandomHand(s, target);
        if (card != null)
        {
            source.getHand().add(card);
            NmsSupport.log(s, "action", NmsSupport.seatName(s, src) + " 抢走了 " + NmsSupport.seatName(s, tgt) + " 的 1 张手牌");
        }
    }

    private void doTrash(NmsGameState s, JsonNode ctx)
    {
        int tgt = NmsSupport.ctxSeat(ctx, "tgt", -1);
        NmsPlayerState target = NmsSupport.player(s, tgt);
        String slot = NmsSupport.ctxStr(ctx, "slot", "");
        if ("JUDGE".equals(slot) && !target.getJudgeArea().isEmpty())
        {
            NmsCard judge = target.getJudgeArea().remove(0);
            NmsSupport.discard(s, judge);
            NmsSupport.log(s, "action", NmsSupport.seatName(s, tgt) + " 判定区的牌被【甩锅】拆掉");
            return;
        }
        NmsCard equip = slot.isBlank() || "JUDGE".equals(slot) ? null : NmsSupport.takeEquip(target, slot);
        if (equip != null)
        {
            NmsSupport.setEquip(target, slot, null);
            NmsSupport.discard(s, equip);
            NmsSupport.log(s, "action", NmsSupport.seatName(s, tgt) + " 的装备被【甩锅】拆掉");
            return;
        }
        NmsCard card = NmsSupport.discardRandomHand(s, target);
        NmsSupport.log(s, "action", NmsSupport.seatName(s, tgt) + " 被【甩锅】弃掉 " + (card == null ? "0" : "1") + " 张手牌");
    }

    private void doAoeStep(NmsGameState s, JsonNode ctx)
    {
        JsonNode others = ctx.path("others");
        int idx = ctx.path("aoeIdx").asInt(0);
        while (idx < others.size())
        {
            int seat = others.get(idx).asInt();
            idx++;
            NmsPlayerState p = NmsSupport.player(s, seat);
            if (!p.isAlive())
            {
                continue;
            }
            ObjectNode merged = ((ObjectNode) ctx.deepCopy()).put("aoeIdx", idx).put("tgt", seat);
            s.setAsk(new NmsInterop.NmsAsk(NmsAskKind.DODGE, seat, askDeadline(false), merged));
            return;
        }
    }

    private void doResolveAlign(NmsGameState s, JsonNode ctx)
    {
        int src = NmsSupport.ctxSeat(ctx, "src", -1);
        int tgt = NmsSupport.ctxSeat(ctx, "tgt", -1);
        NmsPlayerState source = NmsSupport.player(s, src);
        NmsPlayerState target = NmsSupport.player(s, tgt);
        int srcRank = ctx.path("srcRank").asInt(0);
        int tgtRank = ctx.path("tgtRank").asInt(0);
        NmsSupport.log(s, "action", "拼点结果：" + NmsSupport.seatName(s, src) + "（"
                + ctx.path("srcRankShow").asInt(0) + "点） vs " + NmsSupport.seatName(s, tgt) + "（"
                + ctx.path("tgtRankShow").asInt(0) + "点）");
        String mode = NmsSupport.ctxStr(ctx, "mode", "FINE");
        if (srcRank == tgtRank)
        {
            NmsSupport.log(s, "system", "拼点平局，无事发生");
            return;
        }
        NmsPlayerState loser = srcRank < tgtRank ? source : target;
        if ("JIA_XIN".equals(mode))
        {
            if (loser == target)
            {
                int take = Math.min(1000, Math.max(0, s.getCompanyMoney()));
                NmsSupport.changeCompany(s, -take, "加薪谈判");
                checkBossBankrupt(s);
                NmsSupport.changeMoney(s, source, take, "加薪谈判");
                NmsSupport.log(s, "money", NmsSupport.seatName(s, src) + " 谈判成功，从公账取走 " + take + " 元");
            }
            else
            {
                NmsSupport.log(s, "system", "加薪谈判失败");
            }
            return;
        }
        // 会议对齐：小者弃 1 张牌并罚 500 元（入公账）
        NmsSupport.discardRandomHand(s, loser);
        int fine = Math.min(500, Math.max(0, loser.getMoney()));
        NmsSupport.changeMoney(s, loser, -fine, "会议对齐罚款");
        NmsSupport.changeCompany(s, fine, "会议对齐罚款");
        checkBossBankrupt(s);
        NmsSupport.log(s, "money", NmsSupport.seatName(s, loser.getSeat()) + " 拼点失败：弃 1 张牌并罚款 " + fine + " 元");
    }

    // ---- 胜负 ----

    /** 胜负检查（死亡/破产/牌局节点后调用；返回是否终局） */
    private boolean checkWin(NmsGameState s)
    {
        if (s.isFinished())
        {
            return true;
        }
        NmsPlayerState boss = NmsSupport.player(s, s.getBossSeat());
        boolean bossGone = !boss.isAlive() || s.getCompanyMoney() < 0;
        List<NmsPlayerState> alive = NmsSupport.alivePlayers(s);
        if (bossGone)
        {
            List<NmsPlayerState> aliveStaff = alive.stream().filter(p -> !p.isBoss()).toList();
            if (aliveStaff.size() == 1 && aliveStaff.get(0).getRole() == NmsRole.SPY)
            {
                doGameOver(s, "SPY_WIN", "SPY_SIDE", "商业间谍在残局 1v1 中令老板出局");
            }
            else
            {
                doGameOver(s, "WORKER_WIN", "REBEL_SIDE", "老板体力归零/公账破产，牛马员工获胜");
            }
            return true;
        }
        boolean allRebelsDead = alive.stream().noneMatch(p ->
                p.getRole() == NmsRole.SLAVE_WORKER || p.getRole() == NmsRole.SPY);
        if (allRebelsDead)
        {
            doGameOver(s, "BOSS_WIN", "BOSS_SIDE", "牛马员工与商业间谍全部出局，公司方胜利");
            return true;
        }
        return false;
    }

    /** 老板公账破产检查（公账 <0 → 老板退场 → 反方胜利） */
    private void checkBossBankrupt(NmsGameState s)
    {
        if (!s.isFinished() && s.getCompanyMoney() < 0)
        {
            NmsPlayerState boss = NmsSupport.player(s, s.getBossSeat());
            if (boss.isAlive())
            {
                boss.setAlive(false);
                boss.setDeathReason("BANKRUPT");
                s.getDeathOrder().add(boss.getSeat());
                NmsSupport.log(s, "death", "公司公账破产，老板黯然退场（身份：老板）");
            }
            checkWin(s);
        }
    }

    private void doGameOver(NmsGameState s, String result, String camp, String reason)
    {
        s.setFinished(true);
        s.setResult(result);
        s.setWinnerCamp(camp);
        s.setEndReason(reason);
        s.setPhase(null);
        s.setAsk(null);
        s.setCollect(null);
        s.getQueue().clear();
        NmsCamp winnerSide = switch (camp)
        {
            case "BOSS_SIDE" -> NmsCamp.BOSS_SIDE;
            case "SPY_SIDE" -> NmsCamp.SPY_SIDE;
            default -> NmsCamp.REBEL_SIDE;
        };
        for (NmsPlayerState p : s.getPlayers())
        {
            if (p.getRole() != null && p.getRole().getCamp() == winnerSide)
            {
                s.getWinnerSeats().add(p.getSeat());
            }
        }
        NmsSupport.log(s, "system", "对局结束：" + reason + "（胜方：" + winnerSide.getLabel() + "）");
        audit(-1, "GAME_OVER", NmsSupport.obj().put("result", result).put("camp", camp)
                .put("reason", reason), false);
    }

    // ==================================================================
    // 收集完成 / 公司事件
    // ==================================================================

    /** 收集完成：投票入队结算任务（数据由 doVoteResolve 消费并清空）；常驻卡直接应用并清空 */
    private void finishCollect(NmsGameState s)
    {
        NmsInterop.NmsCollect collect = s.getCollect();
        if (collect == null)
        {
            return;
        }
        if ("VOTE".equals(collect.getKind()))
        {
            // 投票收集完成 → 入队计票结算（奖惩/平票裁决链）。
            // 注意：此处不得清空收集——doVoteResolve 要读取票仓，由它消费后清空。
            s.getQueue().addFirst(task(NmsTaskKind.VOTE_RESOLVE, NmsSupport.obj()));
            return;
        }
        s.setCollect(null);
        if (NmsAskKind.SKILL_PICK.name().equals(collect.getKind()))
        {
            for (Map.Entry<Integer, JsonNode> entry : collect.getReplies().entrySet())
            {
                String code = entry.getValue().path("code").asText(null);
                if (code == null || !NmsSkillRegistry.contains(code))
                {
                    continue;
                }
                NmsPlayerState p = NmsSupport.player(s, entry.getKey());
                if (p.hasSkill(code))
                {
                    continue;
                }
                p.getSkills().add(new NmsSkillState(code, NmsSkillRegistry.def(code).level(), 0, 0, "0"));
                NmsSupport.log(s, "system", NmsSupport.seatName(s, entry.getKey()) + " 获得常驻技能【"
                        + NmsSkillRegistry.def(code).name() + "】");
            }
        }
    }

    private void applyCompanyEvent(NmsGameState s, NmsCompanyEventRegistry.NmsCompanyEvent event)
    {
        NmsSupport.log(s, "system", "公司事件【" + event.name() + "】：" + event.description());
        switch (event.code())
        {
            case NmsCompanyEventRegistry.TEAM_BUILDING -> {
                for (NmsPlayerState p : NmsSupport.alivePlayers(s))
                {
                    if (!p.isBoss())
                    {
                        int pay = Math.min(200, Math.max(0, p.getMoney()));
                        NmsSupport.changeMoney(s, p, -pay, "团建聚餐");
                        NmsSupport.changeCompany(s, pay, "团建聚餐");
                    }
                }
                checkBossBankrupt(s);
            }
            case NmsCompanyEventRegistry.PROJECT_BONUS -> {
                for (NmsPlayerState p : NmsSupport.alivePlayers(s))
                {
                    if (!p.isBoss() && s.getCompanyMoney() >= 300)
                    {
                        NmsSupport.changeCompany(s, -300, "项目奖金");
                        NmsSupport.changeMoney(s, p, 300, "项目奖金");
                    }
                }
            }
            case NmsCompanyEventRegistry.COST_DOWN -> NmsSupport.changeCompany(s, 500, "降本增效");
            case NmsCompanyEventRegistry.DECORATE -> {
                for (NmsPlayerState p : NmsSupport.alivePlayers(s))
                {
                    NmsSupport.discardRandomHand(s, p);
                }
            }
            case NmsCompanyEventRegistry.SECRET_OVERTIME -> {
                NmsPlayerState lowest = NmsSupport.alivePlayers(s).stream()
                        .filter(p -> !p.isBoss())
                        .min((a, b) -> Integer.compare(a.getHp(), b.getHp()))
                        .orElse(null);
                if (lowest != null)
                {
                    NmsSupport.draw(s, lowest, 2, "神秘加班");
                }
            }
            case NmsCompanyEventRegistry.WINDFALL -> {
                for (NmsPlayerState p : NmsSupport.alivePlayers(s))
                {
                    if (!p.isBoss())
                    {
                        NmsSupport.draw(s, p, 1, "行业风口");
                    }
                }
            }
            case NmsCompanyEventRegistry.LAYOFF_RUMOR -> {
                // 2026-09-17 平衡性调整：原"所有牛马 -1"改为随机 1 名（全场打击过重）
                List<NmsPlayerState> slaves = NmsSupport.alivePlayers(s).stream()
                        .filter(p -> p.getRole() == NmsRole.SLAVE_WORKER && p.getHp() > 1).toList();
                if (slaves.isEmpty())
                {
                    NmsSupport.log(s, "system", "裁员传闻无人受影响");
                    return;
                }
                NmsPlayerState unlucky = slaves.get(s.getRandom().nextInt(slaves.size()));
                unlucky.setHp(unlucky.getHp() - 1);
                NmsSupport.log(s, "damage", NmsSupport.seatName(s, unlucky.getSeat()) + "（牛马）被裁员传闻波及，体力 -1");
            }
            case NmsCompanyEventRegistry.YEAR_BEST -> {
                s.setVoteBonus(true);
                NmsSupport.log(s, "system", "本轮绩效奖金翻倍（若触发）");
            }
            default -> {
                // NOTHING 无事发生
            }
        }
    }

    // ==================================================================
    // 校验与小工具
    // ==================================================================

    private void require(boolean condition, String message)
    {
        if (!condition)
        {
            throw new com.lxq.common.core.exception.ServiceException(message);
        }
    }

    private void requireAsk(NmsGameState s, NmsAskKind kind, int seat, String message)
    {
        require(s.getAsk() != null && kind.name().equals(s.getAsk().getKind()) && s.getAsk().getSeat() == seat,
                message);
    }

    private NmsPlayerState requireTarget(NmsGameState s, NmsPlayerState p, int target, boolean alive,
            boolean inRange, boolean distanceOne)
    {
        require(target >= 0 && target != p.getSeat(), "请选择合法目标");
        NmsPlayerState tgt = NmsSupport.player(s, target);
        if (alive)
        {
            require(tgt.isAlive(), "目标已出局");
        }
        if (inRange)
        {
            require(!tgt.isImmuneTargets(), "目标处于免疫状态（带薪拉屎）");
            require(NmsSupport.inAttackRange(s, p.getSeat(), target), "目标不在攻击范围内");
        }
        if (distanceOne)
        {
            require(NmsSupport.distance(s, p.getSeat(), target) <= 1, "距离必须为 1");
        }
        return tgt;
    }

    /** 从手牌取 1 张（可校验编码） */
    private NmsCard takeSingle(NmsPlayerState p, List<Long> uids, String expectCode)
    {
        require(uids != null && uids.size() == 1, "请选择 1 张牌");
        NmsCard card = p.findByUid(uids.get(0));
        require(card != null, "所选牌不在你的手牌中");
        if (expectCode != null)
        {
            require(card.code().equals(expectCode), "需要打出" + NmsSupport.cardName(expectCode));
        }
        p.getHand().remove(card);
        return card;
    }

    /** 从手牌取多张（逐张校验并移出；不存在的忽略） */
    private List<NmsCard> takeFromHand(NmsPlayerState p, List<Long> uids)
    {
        List<NmsCard> cards = new ArrayList<>();
        if (uids == null)
        {
            return cards;
        }
        for (Long uid : new HashSet<>(uids))
        {
            NmsCard card = p.findByUid(uid);
            if (card != null)
            {
                p.getHand().remove(card);
                cards.add(card);
            }
        }
        return cards;
    }

    private int countEquips(NmsPlayerState p)
    {
        int count = 0;
        for (NmsCard card : new NmsCard[]{p.getWeapon(), p.getArmor(), p.getHorseDef(), p.getHorseAtk()})
        {
            if (card != null)
            {
                count++;
            }
        }
        return count;
    }

    private NmsCard randomEquip(NmsGameState s, NmsPlayerState p)
    {
        List<NmsCard> equips = new ArrayList<>();
        for (NmsCard card : new NmsCard[]{p.getWeapon(), p.getArmor(), p.getHorseDef(), p.getHorseAtk()})
        {
            if (card != null)
            {
                equips.add(card);
            }
        }
        return equips.isEmpty() ? null : equips.get(s.getRandom().nextInt(equips.size()));
    }

    private String slotOf(NmsPlayerState p, NmsCard equip)
    {
        if (equip.equals(p.getWeapon()))
        {
            return "WEAPON";
        }
        if (equip.equals(p.getArmor()))
        {
            return "ARMOR";
        }
        if (equip.equals(p.getHorseDef()))
        {
            return "HORSE_DEF";
        }
        return "HORSE_ATK";
    }

    private NmsCard firstEquip(NmsPlayerState p)
    {
        for (NmsCard card : new NmsCard[]{p.getWeapon(), p.getArmor(), p.getHorseDef(), p.getHorseAtk()})
        {
            if (card != null)
            {
                return card;
            }
        }
        return null;
    }

    private NmsCard findInDiscard(NmsGameState s, long uid)
    {
        return s.getDiscardPile().stream().filter(card -> card.uid() == uid).findFirst().orElse(null);
    }

    /** 技能预算：budget>0 局级上限；-1 每轮 1 次；0 被动恒可用 */
    private boolean skillBudgetLeft(NmsGameState s, NmsPlayerState p, String code)
    {
        NmsSkillRegistry.NmsSkill def = NmsSkillRegistry.def(code);
        NmsSkillState state = p.skill(code);
        if (state == null)
        {
            return false;
        }
        if (def.budget() == 0)
        {
            return true;
        }
        if (def.budget() < 0)
        {
            return state.getUsedThisRound() < 1;
        }
        return state.getUsedThisGame() < def.budget();
    }

    /** 主动技能发动校验（预算内可用，否则拒绝） */
    private void requireOnce(NmsGameState s, NmsPlayerState p, String code)
    {
        require(p.hasSkill(code), "你没有该常驻技能");
        require(skillBudgetLeft(s, p, code), "该技能使用次数已用完");
    }

    private void useSkillOnce(NmsGameState s, NmsPlayerState p, String code)
    {
        NmsSkillState state = p.skill(code);
        if (state != null)
        {
            state.setUsedThisGame(state.getUsedThisGame() + 1);
            state.setUsedThisRound(state.getUsedThisRound() + 1);
        }
    }

    private void useRoundSkill(NmsGameState s, NmsPlayerState p, String code)
    {
        NmsSkillState state = p.skill(code);
        if (state != null)
        {
            state.setUsedThisRound(state.getUsedThisRound() + 1);
        }
    }

    private String showCard(NmsCard card)
    {
        if (card == null)
        {
            return "（无牌）";
        }
        return card.suit().getSymbol() + rankLabel(card.rank());
    }

    private String rankLabel(int rank)
    {
        return switch (rank)
        {
            case 1 -> "A";
            case 11 -> "J";
            case 12 -> "Q";
            case 13 -> "K";
            default -> String.valueOf(rank);
        };
    }

    private String reasonLabel(String reason)
    {
        return switch (reason)
        {
            case "ATTACK" -> "上强度";
            case "DUEL" -> "出来单挑";
            case "BEI_GUO" -> "背锅";
            case "RETALIATE" -> "甩锅高手";
            case "LIFE_COST" -> "生活成本";
            default -> reason;
        };
    }
}
