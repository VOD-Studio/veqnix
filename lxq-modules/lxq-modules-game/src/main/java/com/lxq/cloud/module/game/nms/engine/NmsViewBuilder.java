package com.lxq.cloud.module.game.nms.engine;

import com.lxq.cloud.module.game.nms.card.NmsCard;
import com.lxq.cloud.module.game.nms.card.NmsCardDef;
import com.lxq.cloud.module.game.nms.card.NmsCardRegistry;
import com.lxq.cloud.module.game.nms.enums.NmsAskKind;
import com.lxq.cloud.module.game.nms.enums.NmsRole;
import com.lxq.cloud.module.game.vo.NmsCardVO;
import com.lxq.cloud.module.game.vo.NmsEcoVO;
import com.lxq.cloud.module.game.vo.NmsLogVO;
import com.lxq.cloud.module.game.vo.NmsOverVO;
import com.lxq.cloud.module.game.vo.NmsPromptVO;
import com.lxq.cloud.module.game.vo.NmsSeatVO;
import com.lxq.cloud.module.game.vo.NmsSkillVO;
import com.lxq.cloud.module.game.vo.NmsStateVO;
import com.lxq.cloud.module.game.vo.NmsTablePlayVO;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 牛马杀按人脱敏快照构建器（防作弊核心：本人类/老板明牌/出局翻牌/终局全亮；
 * 手牌/技能/存款只发本人；询问提示只发被询问者）。
 *
 * <p>座位昵称头像来自数据库装配结果（机器人由服务层覆写昵称），引擎态只提供玩法字段。
 *
 * @author lxq
 */
@Component
public class NmsViewBuilder
{
    /** 机器人昵称池（按座位取，确定性） */
    public static final String[] BOT_NAMES = {
            "卷卷", "摸鱼侠", "PPT战神", "加班狂魔", "会议钉子户", "周报文学家", "工位蹲守者", "带薪如厕王"
    };

    public static String botName(int seat)
    {
        return "AI·" + BOT_NAMES[Math.floorMod(seat, BOT_NAMES.length)];
    }

    /** 单个座位的基础信息装配（DB 行；无引擎态） */
    public NmsSeatVO baseSeat(long roomId, Integer seatNo, Long userId, Integer isBot, String nickName,
            String userName, String avatar)
    {
        NmsSeatVO vo = new NmsSeatVO();
        vo.setRoomId(roomId);
        vo.setSeatNo(seatNo);
        vo.setUserId(userId);
        if (isBot != null && isBot == 1)
        {
            vo.setIsBot(true);
            vo.setNickName(botName(seatNo == null ? 0 : seatNo));
        }
        else
        {
            vo.setIsBot(false);
            vo.setNickName(nickName == null ? userName : nickName);
        }
        vo.setUserName(userName);
        vo.setAvatar(avatar);
        return vo;
    }

    /**
     * 构建我的视角全量快照。
     *
     * @param roomNo     房间号
     * @param s          引擎态（终局时含全量）
     * @param seatBases  座位基础信息（DB 装配，下标=座位号）
     * @param viewerSeat 我的座位（-1=观战者）
     */
    public NmsStateVO forState(Long roomId, String roomNo, NmsGameState s, List<NmsSeatVO> seatBases,
            int viewerSeat)
    {
        NmsStateVO vo = new NmsStateVO();
        vo.setRoomId(roomId);
        vo.setRoomNo(roomNo);
        vo.setGameType("nms");
        vo.setPlayerMode(s.getPlayerMode());
        vo.setBotLevel(s.getBotLevel());
        // 快照只在对局中/终局两态构建（其余状态走简版视图）
        vo.setStatus(s.isFinished() ? "SETTLED" : "PLAYING");
        vo.setRound(s.getRound());
        vo.setPhase(s.getPhase() == null ? null : s.getPhase().name());
        vo.setBossSeat(s.getBossSeat());
        vo.setCompanyMoney(s.getCompanyMoney());
        vo.setCompanyEvent(s.getCompanyEvent());
        if (s.getCompanyEvent() != null)
        {
            var event = NmsCompanyEventRegistry.def(s.getCompanyEvent());
            vo.setCompanyEventName(event.name());
            vo.setCompanyEventDescription(event.description());
        }
        vo.setCompanyEventRound(s.getCompanyEventRound());
        vo.setDrawPileCount(s.getDrawPile().size());
        vo.setDiscardCount(s.getDiscardPile().size());
        vo.setVersion(s.getVersion());
        vo.setServerTime(System.currentTimeMillis());
        vo.setOwnerId(NmsSupport.player(s, s.getOwnerSeat()).getUserId());
        boolean finished = s.isFinished();
        // 座位视图
        List<NmsSeatVO> seats = new ArrayList<>();
        for (NmsPlayerState p : s.getPlayers())
        {
            NmsSeatVO seat = seatBases.get(p.getSeat());
            if (seat == null)
            {
                seat = new NmsSeatVO();
                seat.setSeatNo(p.getSeat());
                seat.setUserId(p.getUserId());
                seat.setIsBot(p.isBot());
                seat.setNickName(p.isBot() ? botName(p.getSeat()) : NmsSupport.seatName(s, p.getSeat()));
            }
            fillSeat(seat, s, p, viewerSeat, finished);
            seats.add(seat);
        }
        vo.setSeats(seats);
        // 我的视角
        boolean member = viewerSeat >= 0 && viewerSeat < s.getPlayerMode();
        vo.setMySeat(member ? viewerSeat : null);
        if (member)
        {
            NmsPlayerState me = NmsSupport.player(s, viewerSeat);
            vo.setMyRole(me.getRole() == null ? null : me.getRole().name());
            vo.setMyHand(me.getHand().stream().map(this::cardVo).toList());
            vo.setMyHp(me.getHp());
            vo.setMyMoney(me.isBoss() ? null : me.getMoney());
            vo.setMyInDebt(me.isInDebt());
            vo.setMySkills(me.getSkills().stream()
                    .map(skill -> skillVo(skill.getCode())).toList());
        }
        // 当前待动作座位（收集中取首个未提交）——不用混合类型三元（int/Integer 拆箱陷阱）
        Integer current = null;
        Long deadlineMs = null;
        if (s.getAsk() != null)
        {
            current = s.getAsk().getSeat();
            deadlineMs = s.getAsk().getDeadline();
        }
        else if (s.getCollect() != null && s.getCollect().getPending() != null
                && !s.getCollect().getPending().isEmpty())
        {
            current = s.getCollect().getPending().get(0);
            deadlineMs = s.getCollect().getDeadline();
        }
        vo.setCurrentSeat(current);
        vo.setDeadline(deadlineMs);
        boolean myTurn = member && current != null && current == viewerSeat;
        vo.setMyTurn(myTurn);
        // 绩效投票进度（公开）
        if (s.getCollect() != null && "VOTE".equals(s.getCollect().getKind()))
        {
            vo.setVoteSubmitted(s.getCollect().getReplies().keySet().stream().sorted().toList());
            vo.setVoteTotal(s.getCollect().getReplies().size() + s.getCollect().getPending().size());
            for (NmsSeatVO seat : seats)
            {
                seat.setVoted(s.getCollect().getReplies().containsKey(seat.getSeatNo())
                        || seat.getAlive() == null || !seat.getAlive());
            }
        }
        // 日志（公开，最近 80 条）
        int logFrom = Math.max(0, s.getLogs().size() - 80);
        vo.setLogs(s.getLogs().subList(logFrom, s.getLogs().size()).stream()
                .map(entry -> new NmsLogVO(entry.getNo(), entry.getText(), entry.getTag())).toList());
        // 桌面出牌记录（公开：只发当前轮次的牌——旧轮出牌不展示，最新一条在末尾；中央出牌区渲染）
        vo.setRecentPlays(s.getTablePlays().stream()
                .filter(play -> play.getRound() == s.getRound())
                .map(play -> new NmsTablePlayVO(play.getNo(), play.getRound(), play.getSeat(),
                        play.getCards().stream().map(this::cardVo).toList(), play.getText()))
                .toList());
        // 经济流水：仅本人 + 公账
        if (member)
        {
            vo.setEcoLogs(s.getEcoLogs().stream()
                    .filter(eco -> eco.getSeat() == -1 || eco.getSeat() == viewerSeat)
                    .map(eco -> new NmsEcoVO(eco.getNo(), eco.getSeat(), eco.getBefore(), eco.getChange(),
                            eco.getAfter(), eco.getReason(), eco.getAt()))
                    .toList());
        }
        // 询问提示（仅被询问者）
        if (member && s.getAsk() != null && s.getAsk().getSeat() == viewerSeat)
        {
            NmsPlayerState me = NmsSupport.player(s, viewerSeat);
            vo.setPrompt(buildPrompt(s, me, s.getAsk()));
        }
        else if (member && s.getCollect() != null && s.getCollect().getPending().contains(viewerSeat))
        {
            vo.setPrompt(buildCollectPrompt(s, NmsSupport.player(s, viewerSeat), s.getCollect()));
        }
        // 可玩性提示（我的出牌阶段）
        if (member && s.getAsk() != null && NmsAskKind.PLAY.name().equals(s.getAsk().getKind())
                && s.getAsk().getSeat() == viewerSeat)
        {
            vo.setPlayTargets(playTargets(s, NmsSupport.player(s, viewerSeat)));
        }
        // 终局
        if (finished)
        {
            vo.setOver(overVo(roomId, roomNo, s, seatBases));
        }
        return vo;
    }

    /** 座位玩法字段填充（身份可见性/手牌数/装备/体力） */
    private void fillSeat(NmsSeatVO seat, NmsGameState s, NmsPlayerState p, int viewerSeat, boolean finished)
    {
        seat.setAlive(p.isAlive());
        seat.setHp(p.getHp());
        seat.setMaxHp(p.getMaxHp());
        seat.setInDebt(p.isInDebt());
        seat.setHandCount(p.getHand().size());
        seat.setWeapon(p.getWeapon() == null ? null : cardVo(p.getWeapon()));
        seat.setArmor(p.getArmor() == null ? null : cardVo(p.getArmor()));
        seat.setHorseDef(p.getHorseDef() == null ? null : cardVo(p.getHorseDef()));
        seat.setHorseAtk(p.getHorseAtk() == null ? null : cardVo(p.getHorseAtk()));
        seat.setJudgeArea(p.getJudgeArea().stream().map(this::cardVo).toList());
        seat.setDeathReason(p.isAlive() ? null : p.getDeathReason());
        // 身份可见性：本人/老板明牌/出局翻牌/终局全亮
        boolean visible = finished || p.getSeat() == viewerSeat || p.getRole() == NmsRole.BOSS || !p.isAlive();
        seat.setRole(visible && p.getRole() != null ? p.getRole().name() : null);
        if (p.isBot() && p.getBotLevel() != null)
        {
            seat.setBotLevel(p.getBotLevel());
        }
        // 常驻技能仅本人可见（终局全亮）
        if (p.getSeat() == viewerSeat || finished)
        {
            seat.setSkills(p.getSkills().stream()
                    .map(skill -> skillVo(skill.getCode())).toList());
        }
    }

    /** 终局明细（全量亮身份） */
    public NmsOverVO overVo(Long roomId, String roomNo, NmsGameState s, List<NmsSeatVO> seatBases)
    {
        NmsOverVO over = new NmsOverVO();
        over.setRoomId(roomId);
        over.setRoomNo(roomNo);
        over.setResult(s.getResult());
        over.setResultLabel(switch (s.getResult() == null ? "" : s.getResult())
        {
            case "BOSS_WIN" -> "公司方胜利";
            case "WORKER_WIN" -> "牛马员工胜利";
            case "SPY_WIN" -> "商业间谍独胜";
            default -> "";
        });
        over.setWinnerCamp(s.getWinnerCamp());
        over.setEndReason(s.getEndReason());
        over.setWinnerSeats(s.getWinnerSeats().stream().sorted().toList());
        over.setDeathOrder(s.getDeathOrder());
        List<NmsSeatVO> seats = new ArrayList<>();
        for (NmsPlayerState p : s.getPlayers())
        {
            NmsSeatVO seat = seatBases.get(p.getSeat());
            if (seat == null)
            {
                seat = new NmsSeatVO();
                seat.setSeatNo(p.getSeat());
                seat.setUserId(p.getUserId());
                seat.setIsBot(p.isBot());
                seat.setNickName(p.isBot() ? botName(p.getSeat()) : NmsSupport.seatName(s, p.getSeat()));
            }
            fillSeat(seat, s, p, -1, true);
            seat.setIsWinner(s.getWinnerSeats().contains(p.getSeat()) ? 1 : 0);
            seats.add(seat);
        }
        over.setSeats(seats);
        return over;
    }

    // ==================== 提示构建 ====================

    private NmsPromptVO buildPrompt(NmsGameState s, NmsPlayerState me, NmsInterop.NmsAsk ask)
    {
        NmsPromptVO prompt = new NmsPromptVO();
        prompt.setKind(ask.getKind());
        prompt.setDeadline(ask.getDeadline());
        NmsAskKind kind = NmsAskKind.valueOf(ask.getKind());
        Map<String, Object> extra = new LinkedHashMap<>();
        prompt.setExtra(extra);
        switch (kind)
        {
            case PLAY -> {
                prompt.setMessage("你的出牌阶段：出牌 / 发动技能 / 结束回合");
                extra.put("upperUsed", me.getUpperUsed());
                extra.put("buyDrawUsed", me.getBuyDrawUsed());
                extra.put("handLimit", NmsSupport.handLimit(s, me));
            }
            case DISCARD -> {
                int need = ask.getCtx().path("need").asInt();
                prompt.setNeed(need);
                prompt.setMessage("手牌超出上限，请弃置 " + need + " 张");
            }
            case DODGE -> {
                prompt.setPlayableCards(me.getHand().stream()
                        .filter(card -> card.code().equals(NmsCardRegistry.WU_SUO))
                        .map(NmsCard::uid).toList());
                int src = NmsSupport.ctxSeat(ask.getCtx(), "src", -1);
                boolean aoe = ask.getCtx().has("others");
                prompt.setMessage(aoe
                        ? NmsSupport.seatName(s, src) + " 的【今晚加班】来袭，是否打出【无所d谓】？"
                        : NmsSupport.seatName(s, src) + " 对你发起攻击，是否打出【无所d谓】？");
            }
            case RESCUE -> {
                int dying = NmsSupport.ctxSeat(ask.getCtx(), "dying", -1);
                List<Long> playable = new ArrayList<>(me.getHand().stream()
                        .filter(card -> card.code().equals(NmsCardRegistry.QING_JIA))
                        .map(NmsCard::uid).toList());
                prompt.setPlayableCards(playable);
                boolean canTeam = me.hasSkill(NmsSkillRegistry.TUAN_DUI)
                        && skillBudgetLeft(me, NmsSkillRegistry.TUAN_DUI) && me.getHand().size() >= 2;
                extra.put("canTeam", canTeam);
                prompt.setMessage(NmsSupport.seatName(s, dying) + " 濒死！是否打出【请假】救援？" + (canTeam ? "（或用【团队协作】）" : ""));
            }
            case SHIELD -> {
                prompt.setPlayableCards(me.getHand().stream().map(NmsCard::uid).toList());
                prompt.setMessage("是否弃 1 张手牌发动【摸鱼护盾】免伤？");
            }
            case RETALIATE -> {
                prompt.setPlayableCards(me.getHand().stream().map(NmsCard::uid).toList());
                prompt.setMessage("是否弃 1 张手牌发动【甩锅高手】反击？");
            }
            case PIERCE -> {
                prompt.setPlayableCards(me.getHand().stream().map(NmsCard::uid).toList());
                prompt.setMessage("是否弃 1 张手牌发动【铁腕管理】令攻击生效？");
            }
            case COUNTER -> {
                prompt.setPlayableCards(me.getHand().stream()
                        .filter(card -> card.code().equals(NmsCardRegistry.YI_DU_BU_HUI))
                        .map(NmsCard::uid).toList());
                prompt.setMessage("是否打出【已读不回】抵消该锦囊？");
            }
            case OKR_CHAIN -> {
                prompt.setPlayableCards(me.getHand().stream()
                        .filter(card -> card.code().equals(NmsCardRegistry.SHANG_QIANG))
                        .map(NmsCard::uid).toList());
                int tgt = NmsSupport.ctxSeat(ask.getCtx(), "tgt", -1);
                prompt.setSuggestTarget(tgt);
                prompt.setMessage("是否发动【OKR】追加上强度？");
            }
            case DUEL -> prompt.setMessage("出来单挑！是否打出【无所d谓】？");
            case ALIGN_PICK -> {
                prompt.setPlayableCards(me.getHand().stream().map(NmsCard::uid).toList());
                boolean srcSide = NmsSupport.ctxStr(ask.getCtx(), "whose", "tgt").equals("src")
                        ? ask.getSeat() == NmsSupport.ctxSeat(ask.getCtx(), "src", -1)
                        : ask.getSeat() == NmsSupport.ctxSeat(ask.getCtx(), "tgt", -1);
                int rivalRank = "src".equals(NmsSupport.ctxStr(ask.getCtx(), "whose", "tgt"))
                        ? ask.getCtx().path("tgtRank").asInt(-1)
                        : ask.getCtx().path("srcRank").asInt(-1);
                prompt.setRivalRank(rivalRank >= 0 ? rivalRank : null);
                prompt.setMessage("会议对齐：请选 1 张手牌拼点");
            }
            case BORROW_BLADE -> {
                prompt.setPlayableCards(me.getHand().stream()
                        .filter(card -> card.code().equals(NmsCardRegistry.SHANG_QIANG))
                        .map(NmsCard::uid).toList());
                prompt.setVictimSeat(NmsSupport.ctxSeat(ask.getCtx(), "victim", -1));
                prompt.setMessage("借刀杀人：对其指定的对象出强，或交出武器");
            }
            case TRADE_ANSWER -> {
                int from = NmsSupport.ctxSeat(ask.getCtx(), "from", -1);
                prompt.setFromSeat((long) from);
                prompt.setMoney(ask.getCtx().path("money").asInt());
                prompt.setMessage(NmsSupport.seatName(s, from) + " 向你发起交易，是否接受？");
            }
            case BORROW_ANSWER -> {
                prompt.setDebtorSeat(NmsSupport.ctxSeat(ask.getCtx(), "debtor", -1));
                prompt.setBorrowAmount(ask.getCtx().path("amount").asInt());
                prompt.setMessage(NmsSupport.seatName(s, prompt.getDebtorSeat()) + " 向你借款 "
                        + prompt.getBorrowAmount() + " 元，是否出借？");
            }
            case BOSS_TIE -> {
                String stage = NmsSupport.ctxStr(ask.getCtx(), "stage", "high");
                prompt.setStage(stage);
                prompt.setTied(NmsSupport.ctxSeatList(ask.getCtx(),
                        "high".equals(stage) ? "highTied" : "lowTied"));
                prompt.setMessage("high".equals(stage) ? "最高票平票，请指定最佳员工" : "最低票平票，请指定绩效背锅者");
            }
            case BOSS_FINE -> {
                prompt.setFine(ask.getCtx().path("fine").asInt());
                prompt.setMessage("公账充足，是否追加指定 1 人罚款 " + prompt.getFine() + " 元？");
            }
            default -> prompt.setMessage("请做出选择");
        }
        return prompt;
    }

    private NmsPromptVO buildCollectPrompt(NmsGameState s, NmsPlayerState me, NmsInterop.NmsCollect collect)
    {
        NmsPromptVO prompt = new NmsPromptVO();
        prompt.setKind(collect.getKind());
        prompt.setDeadline(collect.getDeadline());
        if ("VOTE".equals(collect.getKind()))
        {
            prompt.setMessage("绩效考核：暗投 1 票给你认为的本轮最佳（超时视为弃权）");
            prompt.setCandidates(NmsSupport.alivePlayers(s).stream()
                    .map(NmsPlayerState::getSeat)
                    .filter(seat -> seat != me.getSeat()).toList());
        }
        else if (NmsAskKind.SKILL_PICK.name().equals(collect.getKind()))
        {
            prompt.setMessage(collect.getCtx().path("label").asText("常驻卡 2 选 1") + "（超时自动选第一张）");
            List<NmsSkillVO> vos = new ArrayList<>();
            collect.getCtx().path("offers").path(String.valueOf(me.getSeat())).forEach(code ->
                    vos.add(skillVo(code.asText())));
            prompt.setOffers(vos);
        }
        return prompt;
    }

    public NmsSkillVO skillVo(String code)
    {
        NmsSkillRegistry.NmsSkill def = NmsSkillRegistry.def(code);
        String budgetLabel;
        if (def.passive())
        {
            budgetLabel = "锁定技";
        }
        else if (def.budget() < 0)
        {
            budgetLabel = "每轮 1 次";
        }
        else
        {
            budgetLabel = "每局 " + def.budget() + " 次";
        }
        return new NmsSkillVO(def.code(), def.name(), def.level(), def.passive(), budgetLabel, def.description());
    }

    /** 我的出牌阶段可玩性提示：cardUid → 合法目标座位（展示用；服务端仍全量校验） */
    public Map<Long, List<Integer>> playTargets(NmsGameState s, NmsPlayerState me)
    {
        Map<Long, List<Integer>> result = new LinkedHashMap<>();
        for (NmsCard card : me.getHand())
        {
            List<Integer> targets = new ArrayList<>();
            switch (card.code())
            {
                case NmsCardRegistry.SHANG_QIANG -> {
                    if (!me.isForbidAttack() && me.getUpperUsed() < 1)
                    {
                        collectRangeTargets(s, me, targets, false);
                    }
                }
                case NmsCardRegistry.CHU_LAI_DAN_TIAO -> {
                    // 任意其他存活玩家（无距离限制）——此前漏配导致前端无目标可选、这张牌打不出去
                    for (NmsPlayerState p : NmsSupport.alivePlayers(s))
                    {
                        if (p.getSeat() != me.getSeat() && !p.isImmuneTargets())
                        {
                            targets.add(p.getSeat());
                        }
                    }
                }
                case NmsCardRegistry.QIANG_GONG -> {
                    boolean noLimit = me.hasSkill(NmsSkillRegistry.YUE_JI);
                    for (NmsPlayerState p : NmsSupport.alivePlayers(s))
                    {
                        if (p.getSeat() != me.getSeat() && !p.isImmuneTargets()
                                && p.getHand().size() + countEquipsSafe(p) > 0
                                && (noLimit || NmsSupport.distance(s, me.getSeat(), p.getSeat()) <= 1))
                        {
                            targets.add(p.getSeat());
                        }
                    }
                }
                case NmsCardRegistry.SHUAI_GUO -> {
                    for (NmsPlayerState p : NmsSupport.alivePlayers(s))
                    {
                        if (p.getSeat() != me.getSeat()
                                && p.getHand().size() + countEquipsSafe(p) + p.getJudgeArea().size() > 0)
                        {
                            targets.add(p.getSeat());
                        }
                    }
                }
                case NmsCardRegistry.JIE_DAO_SHA_REN -> {
                    for (NmsPlayerState p : NmsSupport.alivePlayers(s))
                    {
                        if (p.getSeat() != me.getSeat() && p.getWeapon() != null)
                        {
                            targets.add(p.getSeat());
                        }
                    }
                }
                case NmsCardRegistry.HUI_YI_DUI_QI -> {
                    for (NmsPlayerState p : NmsSupport.alivePlayers(s))
                    {
                        if (p.getSeat() != me.getSeat() && !p.getHand().isEmpty())
                        {
                            targets.add(p.getSeat());
                        }
                    }
                }
                case NmsCardRegistry.TIAO_XIU, NmsCardRegistry.BO_HUI_SHEN_PI, NmsCardRegistry.BEI_GUO -> {
                    for (NmsPlayerState p : NmsSupport.alivePlayers(s))
                    {
                        if (p.getSeat() != me.getSeat() && p.getJudgeArea().stream()
                                .noneMatch(item -> item.code().equals(card.code())))
                        {
                            targets.add(p.getSeat());
                        }
                    }
                }
                case NmsCardRegistry.MO_YU, NmsCardRegistry.QING_JIA ->
                        targets.add(me.getSeat());
                case NmsCardRegistry.DAI_XIN_LA_SHI -> targets.add(me.getSeat());
                default -> {
                    // 画大饼/今晚加班/工作不饱和/带薪拉屎：无目标选择
                }
            }
            result.put(card.uid(), targets);
        }
        return result;
    }

    private void collectRangeTargets(NmsGameState s, NmsPlayerState me, List<Integer> targets, boolean unused)
    {
        for (NmsPlayerState p : NmsSupport.alivePlayers(s))
        {
            if (p.getSeat() != me.getSeat() && !p.isImmuneTargets()
                    && NmsSupport.inAttackRange(s, me.getSeat(), p.getSeat()))
            {
                targets.add(p.getSeat());
            }
        }
    }

    private int countEquipsSafe(NmsPlayerState p)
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

    private boolean skillBudgetLeft(NmsPlayerState p, String code)
    {
        NmsSkillRegistry.NmsSkill def = NmsSkillRegistry.def(code);
        NmsSkillState state = p.skill(code);
        if (state == null)
        {
            return false;
        }
        if (def.passive() || def.budget() == 0)
        {
            return true;
        }
        if (def.budget() < 0)
        {
            return state.getUsedThisRound() < 1;
        }
        return state.getUsedThisGame() < def.budget();
    }

    public NmsCardVO cardVo(NmsCard card)
    {
        NmsCardDef def = NmsCardRegistry.def(card.code());
        return new NmsCardVO(card.uid(), card.code(), def.name(), card.suit().name(), card.rank(),
                def.type().name(), def.slot() == null ? null : def.slot().name(),
                def.range() > 0 ? def.range() : null, def.description());
    }
}
