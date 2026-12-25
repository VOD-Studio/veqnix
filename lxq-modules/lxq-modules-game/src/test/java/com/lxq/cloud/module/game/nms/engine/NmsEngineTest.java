package com.lxq.cloud.module.game.nms.engine;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.lxq.cloud.module.game.nms.card.NmsCard;
import com.lxq.cloud.module.game.nms.card.NmsCardRegistry;
import com.lxq.cloud.module.game.nms.enums.NmsAskKind;
import com.lxq.cloud.module.game.nms.enums.NmsPhase;
import com.lxq.cloud.module.game.nms.enums.NmsRole;
import com.lxq.common.core.exception.ServiceException;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 牛马杀引擎核心规则测试（身份配置/攻击防御/濒死救援/死亡奖惩/胜负/距离/快照序列化）。
 *
 * @author lxq
 */
class NmsEngineTest
{
    private final NmsEngine engine = new NmsEngine(new NmsEngine.NmsGameConfig(30, 60));

    // ==================== 开局 ====================

    @Test
    void newGameShouldAssignRolesPerPlayerCount()
    {
        int[][] expected = {
                {4, 1, 1, 1, 1}, {5, 1, 1, 2, 1}, {6, 1, 1, 3, 1}, {7, 1, 2, 3, 1}, {8, 1, 2, 4, 1}
        };
        for (int[] row : expected)
        {
            NmsGameState s = newGame(row[0]);
            int boss = 0;
            int loyal = 0;
            int slave = 0;
            int spy = 0;
            for (NmsPlayerState p : s.getPlayers())
            {
                switch (p.getRole())
                {
                    case BOSS -> {
                        boss++;
                        assertEquals(6, p.getHp(), "老板 6 体力");
                        assertEquals(0, p.getMoney(), "老板无个人存款");
                    }
                    case LOYAL_STAFF -> {
                        loyal++;
                        assertEquals(4, p.getHp());
                        assertEquals(3000, p.getMoney());
                    }
                    case SLAVE_WORKER -> slave++;
                    case SPY -> spy++;
                }
            }
            assertEquals(row[1], boss, row[0] + " 人局老板数");
            assertEquals(row[2], loyal, row[0] + " 人局忠实员工数");
            assertEquals(row[3], slave, row[0] + " 人局牛马数");
            assertEquals(row[4], spy, row[0] + " 人局间谍数");
            assertEquals(5000, s.getCompanyMoney(), "公账初始 5000");
            assertEquals(NmsRole.BOSS, s.getPlayers().get(s.getBossSeat()).getRole(),
                    "bossSeat 与实际老板一致");
        }
    }

    @Test
    void newGameShouldDeal4CardsAndOfferSkillPicks()
    {
        NmsGameState s = newGame(4);
        for (NmsPlayerState p : s.getPlayers())
        {
            assertEquals(4, p.getHand().size(), "始手牌 4 张");
        }
        assertNotNull(s.getCollect());
        assertEquals(NmsAskKind.SKILL_PICK.name(), s.getCollect().getKind());
        assertEquals(108 - 16, s.getDrawPile().size(), "牌堆 = 108 - 手牌");
    }

    @Test
    void afterSkillPickFirstTurnShouldBeBossWithPlayPrompt()
    {
        NmsGameState s = newGame(4);
        submitAllSkillPicks(s);
        assertEquals(4, s.getPlayers().stream().filter(p -> !p.getSkills().isEmpty()).count(),
                "全员获得 1 个常驻技能");
        assertEquals(s.getBossSeat(), s.getTurnSeat(), "老板先手");
        assertNotNull(s.getAsk());
        assertEquals(NmsAskKind.PLAY.name(), s.getAsk().getKind());
    }

    // ==================== 攻击/防御/濒死/死亡 ====================

    @Test
    void attackShouldDamageTargetWithoutDodge() throws Exception
    {
        NmsGameState s = startedGame(4);
        int attacker = s.getTurnSeat();
        NmsPlayerState me = s.getPlayers().get(attacker);
        int target = nextAlive(s, attacker);
        NmsPlayerState victim = s.getPlayers().get(target);
        victim.getHand().clear();
        NmsCard attack = giveHand(s, me, NmsCardRegistry.SHANG_QIANG);
        engine.drain(s);
        engine.act(s, attacker, new NmsEngine.NmsActionReq("play_card", List.of(attack.uid()),
                target, null, null, null, null));
        settleToPlayAsk(s);
        assertEquals(3, victim.getHp(), "无防御时受 1 点伤害");
        assertTrue(s.getAsk() == null || NmsAskKind.PLAY.name().equals(s.getAsk().getKind()),
                "攻击链结束后应回到出牌询问");
    }

    @Test
    void dodgeAskThenTimeoutShouldHitAndDyingShouldStartFromVictim() throws Exception
    {
        NmsGameState s = startedGame(4);
        int attacker = s.getTurnSeat();
        NmsPlayerState me = s.getPlayers().get(attacker);
        int target = nextAlive(s, attacker);
        NmsPlayerState victim = s.getPlayers().get(target);
        victim.getHand().clear();
        victim.setHp(1);
        NmsCard attack = giveHand(s, me, NmsCardRegistry.SHANG_QIANG);
        engine.drain(s);
        engine.act(s, attacker, new NmsEngine.NmsActionReq("play_card", List.of(attack.uid()),
                target, null, null, null, null));
        assertEquals(NmsAskKind.DODGE.name(), s.getAsk().getKind(), "目标被询问【无所d谓】");
        engine.onTimeout(s);
        assertEquals(NmsAskKind.RESCUE.name(), s.getAsk().getKind());
        assertEquals(target, s.getAsk().getSeat(), "濒死玩家最先被询问");
        while (s.getAsk() != null && NmsAskKind.RESCUE.name().equals(s.getAsk().getKind()))
        {
            engine.reply(s, s.getAsk().getSeat(), NmsEngine.NmsReplyReq.decline());
        }
        if (!s.isFinished())
        {
            assertFalse(victim.isAlive(), "无人救援则死亡");
            assertEquals(1, s.getDeathOrder().size());
        }
    }

    @Test
    void rescueWithQingJiaShouldSaveDyingPlayer() throws Exception
    {
        NmsGameState s = startedGame(4);
        int attacker = s.getTurnSeat();
        int target = nextAlive(s, attacker);
        NmsPlayerState victim = s.getPlayers().get(target);
        victim.getHand().clear();
        victim.setHp(1);
        int rescuer = nextAlive(s, target);
        NmsCard qingjia = giveHand(s, s.getPlayers().get(rescuer), NmsCardRegistry.QING_JIA);
        NmsCard attack = giveHand(s, s.getPlayers().get(attacker), NmsCardRegistry.SHANG_QIANG);
        engine.drain(s);
        engine.act(s, attacker, new NmsEngine.NmsActionReq("play_card", List.of(attack.uid()),
                target, null, null, null, null));
        engine.onTimeout(s); // 目标不响应攻击
        assertEquals(NmsAskKind.RESCUE.name(), s.getAsk().getKind());
        engine.reply(s, target, NmsEngine.NmsReplyReq.decline());
        if (s.getAsk() != null && s.getAsk().getSeat() == rescuer)
        {
            engine.reply(s, rescuer, new NmsEngine.NmsReplyReq("yes", List.of(qingjia.uid()),
                    null, null, null));
        }
        assertEquals(1, victim.getHp(), "被【请假】救回 1 点体力");
        assertTrue(victim.isAlive());
    }

    @Test
    void killingSlaveShouldRewardKillerWithCardsAndMoney() throws Exception
    {
        NmsGameState s = startedGame(4);
        int attacker = s.getTurnSeat();
        NmsPlayerState killer = s.getPlayers().get(attacker);
        int target = nextAlive(s, attacker);
        NmsPlayerState victim = s.getPlayers().get(target);
        victim.setRole(NmsRole.SLAVE_WORKER);
        victim.getHand().clear();
        victim.setHp(1);
        int killerHandBefore = killer.getHand().size();
        int companyBefore = s.getCompanyMoney();
        NmsCard attack = giveHand(s, killer, NmsCardRegistry.SHANG_QIANG);
        engine.drain(s);
        engine.act(s, attacker, new NmsEngine.NmsActionReq("play_card", List.of(attack.uid()),
                target, null, null, null, null));
        engine.onTimeout(s);
        while (s.getAsk() != null && NmsAskKind.RESCUE.name().equals(s.getAsk().getKind()))
        {
            engine.reply(s, s.getAsk().getSeat(), NmsEngine.NmsReplyReq.decline());
        }
        assertFalse(victim.isAlive());
        assertEquals(killerHandBefore + 2, killer.getHand().size(), "击杀牛马摸 2 张");
        assertEquals(1000, companyBefore - s.getCompanyMoney(), "公账发 1000 悬赏");
    }

    @Test
    void bossKillingLoyalShouldConfiscateHandAndEquipment() throws Exception
    {
        NmsGameState s = startedGame(4);
        int bossSeat = s.getBossSeat();
        NmsPlayerState boss = s.getPlayers().get(bossSeat);
        int target = nextAlive(s, bossSeat);
        NmsPlayerState victim = s.getPlayers().get(target);
        victim.setRole(NmsRole.LOYAL_STAFF);
        victim.getHand().clear();
        victim.setHp(1);
        giveHand(s, boss, NmsCardRegistry.WU_SUO);
        NmsCard attack = giveHand(s, boss, NmsCardRegistry.SHANG_QIANG);
        engine.drain(s);
        engine.act(s, bossSeat, new NmsEngine.NmsActionReq("play_card", List.of(attack.uid()),
                target, null, null, null, null));
        engine.onTimeout(s);
        while (s.getAsk() != null && NmsAskKind.RESCUE.name().equals(s.getAsk().getKind()))
        {
            engine.reply(s, s.getAsk().getSeat(), NmsEngine.NmsReplyReq.decline());
        }
        assertFalse(victim.isAlive());
        assertEquals(0, boss.getHand().size(), "误杀忠臣清空手牌");
        assertNull(boss.getWeapon(), "误杀忠臣无武器");
        assertTrue(boss.isForbidAttack(), "禁止上强度惩罚");
        assertEquals(Integer.valueOf(bossSeat), victim.getKillerSeat());
    }

    // ==================== 胜负 ====================

    @Test
    void gameShouldEndWhenBossDiesWithRebelsAlive() throws Exception
    {
        NmsGameState s = startedGame(4);
        NmsPlayerState boss = s.getPlayers().get(s.getBossSeat());
        boss.setAlive(false);
        boss.setHp(0);
        assertTrue(invokeCheckWin(s));
        assertEquals("WORKER_WIN", s.getResult());
        assertTrue(s.isFinished());
        assertFalse(s.getWinnerSeats().isEmpty());
    }

    @Test
    void gameShouldEndAsSpyWinOnlyInEndgame() throws Exception
    {
        NmsGameState s = startedGame(4);
        for (NmsPlayerState p : s.getPlayers())
        {
            if (!p.isBoss() && p.getRole() != NmsRole.SPY)
            {
                p.setAlive(false);
            }
        }
        NmsPlayerState boss = s.getPlayers().get(s.getBossSeat());
        boss.setAlive(false);
        assertTrue(invokeCheckWin(s));
        assertEquals("SPY_WIN", s.getResult(), "残局 1v1 间谍击杀老板 → 间谍独胜");
    }

    @Test
    void companyBankruptShouldEndGameAsRebelWin() throws Exception
    {
        NmsGameState s = startedGame(4);
        s.setCompanyMoney(-1);
        invokeCheckBankrupt(s);
        assertTrue(s.isFinished());
        assertEquals("WORKER_WIN", s.getResult());
    }

    // ==================== 距离与出牌限制 ====================

    @Test
    void distanceShouldBeSymmetricAndBbaShouldAddOne() throws Exception
    {
        NmsGameState s = startedGame(5);
        for (int i = 0; i < 5; i++)
        {
            for (int j = 0; j < 5; j++)
            {
                if (i == j)
                {
                    continue;
                }
                assertEquals(NmsSupport.distance(s, i, j), NmsSupport.distance(s, j, i),
                        "无坐骑时距离对称");
                assertTrue(NmsSupport.distance(s, i, j) >= 1 && NmsSupport.distance(s, i, j) <= 2,
                        "5 人局无坐骑距离 1~2");
            }
        }
        // BBA：他人计算与你的距离 +1
        NmsCard bba = NmsCardRegistry.buildDeck().stream()
                .filter(card -> card.code().equals(NmsCardRegistry.BBA)).findFirst().orElseThrow();
        s.getPlayers().get(0).setHorseDef(bba);
        assertEquals(2, NmsSupport.distance(s, 1, 0), "他人计算与 BBA 持有者距离 +1");
        assertEquals(1, NmsSupport.distance(s, 0, 1), "BBA 不影响自己计算与他人的距离");
    }

    @Test
    void playPhaseShouldEnforceUpperIntensityOncePerTurn() throws Exception
    {
        NmsGameState s = startedGame(4);
        int seat = s.getTurnSeat();
        NmsPlayerState me = s.getPlayers().get(seat);
        NmsCard a1 = giveHand(s, me, NmsCardRegistry.SHANG_QIANG);
        NmsCard a2 = giveHand(s, me, NmsCardRegistry.SHANG_QIANG);
        int target = nextAlive(s, seat);
        s.getPlayers().get(target).getHand().clear();
        engine.drain(s);
        engine.act(s, seat, new NmsEngine.NmsActionReq("play_card", List.of(a1.uid()),
                target, null, null, null, null));
        settleToPlayAsk(s);
        if (!s.isFinished())
        {
            assertThrows(ServiceException.class, () -> engine.act(s, seat,
                            new NmsEngine.NmsActionReq("play_card", List.of(a2.uid()), target, null, null, null, null)),
                    "第二张【上强度】应被拒绝（每回合限 1 张）");
        }
    }

    @Test
    void playingCardYouDoNotHoldShouldBeRejected() throws Exception
    {
        NmsGameState s = startedGame(4);
        int seat = s.getTurnSeat();
        NmsPlayerState me = s.getPlayers().get(seat);
        // 构造一张局内不存在的"幽灵牌"（uid 全局唯一不碰撞）
        NmsCard ghost = new NmsCard(99999L, NmsCardRegistry.SHANG_QIANG,
                com.lxq.cloud.module.game.nms.enums.NmsSuit.SPADE, 5);
        engine.drain(s);
        assertThrows(ServiceException.class, () -> engine.act(s, seat,
                        new NmsEngine.NmsActionReq("play_card", List.of(ghost.uid()), nextAlive(s, seat),
                                null, null, null, null)),
                "不持有的牌不得使用（防作弊核心）");
    }

    // ==================== 轮次结算与 AOE（回归：整圈顺序/轮次计数/今晚加班） ====================

    @Test
    void fullCircleShouldSettleOnceAndAdvanceRound() throws Exception
    {
        NmsGameState s = startedGame(4);
        for (int i = 0; i < 4; i++)
        {
            endOneTurn(s);
        }
        assertEquals(2, s.getRound(), "整圈结算后轮次应推进到 2（修复前恒为 1）");
        assertEquals(1, s.getLogs().stream().filter(l -> l.getText().contains("进入轮次结算")).count(),
                "一圈恰好结算一次（修复前会重复结算/滞后结算）");
        assertEquals(s.getBossSeat(), s.getTurnSeat(), "新回合从圈首（老板）开始");
        assertNotNull(s.getAsk());
        assertEquals(NmsAskKind.PLAY.name(), s.getAsk().getKind(), "新回合出牌询问已挂出");
        for (NmsPlayerState p : s.getPlayers())
        {
            if (!p.isBoss())
            {
                // 项目奖金可能抵消生活成本，按流水核实每人恰好扣款一次。
                assertEquals(List.of(-NmsSupport.LIFE_COST), s.getEcoLogs().stream()
                        .filter(log -> log.getSeat() == p.getSeat() && "生活成本".equals(log.getReason()))
                        .map(NmsInterop.NmsEcoLog::getChange).toList());
            }
        }
    }

    @Test
    void threeCirclesShouldTriggerPerformanceVoteAndResolve() throws Exception
    {
        NmsGameState s = startedGame(4);
        for (int i = 0; i < 12; i++)
        {
            endOneTurn(s);
        }
        assertEquals(4, s.getRound(), "三圈后轮次为 4");
        assertTrue(s.getLogs().stream().anyMatch(l -> l.getText().contains("全员暗投开始")),
                "第 3 轮整圈后应触发绩效暗投（修复前轮次恒为 1 永不触发）");
        assertTrue(s.getLogs().stream().anyMatch(l -> l.getText().contains("票")),
                "投票已被计票结算（机器人预填了有效票，修复前收完即被丢弃）");
        assertNull(s.getCollect(), "投票收集已被消费并结算");
        assertNotNull(s.getAsk());
        assertEquals(NmsAskKind.PLAY.name(), s.getAsk().getKind(), "投票结算后对局继续");
    }

    @Test
    void jinWanJiaBanShouldHitEveryOtherPlayerAndContinue() throws Exception
    {
        NmsGameState s = startedGame(4);
        int caster = s.getTurnSeat();
        NmsPlayerState me = s.getPlayers().get(caster);
        for (NmsPlayerState p : s.getPlayers())
        {
            if (p.getSeat() != caster)
            {
                p.getHand().clear();
            }
        }
        NmsCard aoe = giveHand(s, me, NmsCardRegistry.JIN_WAN_JIA_BAN);
        engine.drain(s);
        engine.act(s, caster, new NmsEngine.NmsActionReq("play_card", List.of(aoe.uid()),
                null, null, null, null, null));
        settleToPlayAsk(s);
        for (NmsPlayerState p : s.getPlayers())
        {
            if (p.getSeat() != caster && p.isAlive())
            {
                assertEquals(3, p.getHp(), "【今晚加班】应对其余每人各造成 1 点伤害（修复前只打第一个且崩溃）");
            }
        }
        assertTrue(s.getAsk() == null || NmsAskKind.PLAY.name().equals(s.getAsk().getKind()),
                "AOE 链结算后回到出牌询问（修复前座位越界异常卡死房间）");
        assertTrue(s.getTablePlays().stream().anyMatch(play -> play.getSeat() == caster
                        && play.getCards().get(0).code().equals(NmsCardRegistry.JIN_WAN_JIA_BAN)),
                "打出【今晚加班】应记入桌面出牌记录");
    }

    // ==================== 判定续链与停滞自愈（回归：2026-09-17 冻结事故） ====================

    @Test
    void delayCardJudgeShouldContinueTurnFlow() throws Exception
    {
        NmsGameState s = startedGame(4);
        int seat = s.getTurnSeat();
        int next = nextAlive(s, seat);
        NmsPlayerState victim = s.getPlayers().get(next);
        // 给下家判定区塞一张非梅花【驳回审批】（判完必须继续走摸牌/出牌，修复前冻结在 JUDGE）
        NmsCard card = takeFromPiles(s, NmsCardRegistry.BO_HUI_SHEN_PI,
                item -> item.suit() != com.lxq.cloud.module.game.nms.enums.NmsSuit.CLUB);
        // 取牌之后再清空全场手牌，牌可能全在手里：避免随机技能（卷王多摸）致手牌超限，回合尾先进弃牌询问干扰断言
        s.getPlayers().forEach(p -> p.getHand().clear());
        victim.getJudgeArea().add(card);
        engine.act(s, seat, NmsEngine.NmsActionReq.of("end"));
        assertNotNull(s.getAsk(), "判定后回合链必须继续（修复前队列空转整房冻结）");
        assertEquals(NmsAskKind.PLAY.name(), s.getAsk().getKind(), "判定结算后应推进到下家出牌询问");
        assertEquals(next, s.getAsk().getSeat());
        assertTrue(victim.getJudgeArea().isEmpty(), "判定牌已消耗");
        assertEquals(0, victim.getHand().size(), "非梅花驳回审批：跳过摸牌阶段");
        assertTrue(s.getLogs().stream().anyMatch(l -> l.getText().contains("跳过摸牌阶段")));
    }

    @Test
    void tiaoXiuJudgeShouldContinueTurnFlow() throws Exception
    {
        NmsGameState s = startedGame(4);
        int seat = s.getTurnSeat();
        int next = nextAlive(s, seat);
        NmsPlayerState victim = s.getPlayers().get(next);
        NmsCard card = takeFromPiles(s, NmsCardRegistry.TIAO_XIU,
                item -> item.suit() != com.lxq.cloud.module.game.nms.enums.NmsSuit.HEART);
        // 取牌之后再清空全场手牌，牌可能全在手里：随机技能（卷王多摸）可能让回合玩家手牌超限，弃牌询问会截断回合链
        s.getPlayers().forEach(p -> p.getHand().clear());
        victim.getJudgeArea().add(card);
        engine.act(s, seat, NmsEngine.NmsActionReq.of("end"));
        assertNotNull(s.getAsk(), "调休判定后回合链必须继续");
        assertEquals(NmsAskKind.PLAY.name(), s.getAsk().getKind());
        assertEquals(NmsSupport.nextAlive(s, next), s.getAsk().getSeat(),
                "调休跳过出牌阶段：该家回合直接收尾，询问再下家");
        assertEquals(2, victim.getHand().size(), "调休只跳过出牌阶段，不跳过摸牌");
    }

    @Test
    void stalledJudgeStateShouldBeRepaired() throws Exception
    {
        NmsGameState s = startedGame(4);
        // 人为制造历史冻结现场：阶段 JUDGE、队列空、无询问/收集（等同事故快照）
        s.getQueue().clear();
        s.setPhase(NmsPhase.JUDGE);
        s.setAsk(null);
        s.setCollect(null);
        List<NmsEngine.NmsAudit> audits = engine.repair(s);
        assertFalse(audits.isEmpty(), "停滞现场应被修复并产出审计行");
        assertNotNull(s.getAsk());
        assertEquals(NmsAskKind.PLAY.name(), s.getAsk().getKind(), "修复后回到出牌询问");
    }

    @Test
    void engineLogsShouldUseNickNamesInsteadOfSeatNumbers() throws Exception
    {
        List<NmsEngine.NmsSeatInit> inits = new ArrayList<>();
        for (int i = 0; i < 4; i++)
        {
            inits.add(new NmsEngine.NmsSeatInit(100L + i, false, "NORMAL", "员工" + i));
        }
        NmsGameState s = engine.newGame(7L, inits, "NORMAL");
        submitAllSkillPicks(s);
        int seat = s.getTurnSeat();
        engine.act(s, seat, NmsEngine.NmsActionReq.of("end"));
        assertTrue(s.getLogs().stream().anyMatch(l -> l.getText().contains("员工" + seat)),
                "日志应显示昵称");
        assertTrue(s.getLogs().stream().noneMatch(l -> l.getText().matches(".*P\\d.*")),
                "日志不得出现 P 编号（全员昵称化）");
        assertTrue(s.getTablePlays().stream().noneMatch(play -> play.getText().contains("P")),
                "桌面出牌记录不落 P 编号");
    }

    // ==================== 经济平衡（2026-09-17 调整） ====================

    @Test
    void voteBonusShouldBePaidByCompanyNotPrinted() throws Exception
    {
        NmsGameState s = startedGame(4);
        s.setCompanyMoney(5000);
        int winner = s.getTurnSeat();
        NmsPlayerState winnerState = s.getPlayers().get(winner);
        int moneyBefore = winnerState.getMoney();
        // 只给最高票（带 lowSeat 时背锅罚金会回流公账，抵消奖金支出，无法验证单向）
        ObjectNode ctx = NmsSupport.obj().put("amount", 1500).put("highSeat", winner);
        invokeVoteResolve2(s, ctx);
        assertEquals(1500, winnerState.getMoney() - moneyBefore, "最高票应获奖 1500");
        assertEquals(3500, s.getCompanyMoney(), "奖金必须由公账支付（修复前凭空印钱，公账不减）");
    }

    @Test
    void voteBonusShouldCapAtCompanyBalance() throws Exception
    {
        NmsGameState s = startedGame(4);
        s.setCompanyMoney(400);
        int winner = s.getTurnSeat();
        NmsPlayerState winnerState = s.getPlayers().get(winner);
        int moneyBefore = winnerState.getMoney();
        ObjectNode ctx = NmsSupport.obj().put("amount", 1500).put("highSeat", winner);
        invokeVoteResolve2(s, ctx);
        assertEquals(400, winnerState.getMoney() - moneyBefore, "公账不足时发到空");
        assertEquals(0, s.getCompanyMoney());
    }

    @Test
    void lifeCostShouldUseConfiguredAmount() throws Exception
    {
        // 默认配置 300 元/圈、100 元入账（公账侧受随机公司事件影响，不作确定性断言）
        NmsGameState s = startedGame(4);
        int staff = -1;
        for (int i = 0; i < 4; i++)
        {
            int seat = (s.getTurnSeat() + i) % 4;
            if (!s.getPlayers().get(seat).isBoss())
            {
                staff = seat;
                break;
            }
        }
        NmsPlayerState p = s.getPlayers().get(staff);
        for (int i = 0; i < 4; i++)
        {
            endOneTurn(s);
        }
        // 直接查经济流水（随机公司事件也会动钱，不能用余额差断言）
        final int staffSeat = staff;
        int lifeCost = s.getEcoLogs().stream()
                .filter(eco -> eco.getSeat() == staffSeat && "生活成本".equals(eco.getReason()))
                .mapToInt(NmsInterop.NmsEcoLog::getChange).sum();
        java.util.List<NmsInterop.NmsEcoLog> incomeEntries = s.getEcoLogs().stream()
                .filter(eco -> "生活成本入账".equals(eco.getReason())).toList();
        assertEquals(-300, lifeCost, "生活成本应为配置值 300 元（原 500 过重）");
        assertEquals(3, incomeEntries.size(), "3 名员工各入账一笔");
        assertTrue(incomeEntries.stream().allMatch(eco -> eco.getChange() == 100),
                "每名员工仅 100 元转入公账（其余 200 离场，防公账通胀）");
    }

    @Test
    void beiGuoShouldOnlyTriggerOnLowSpades() throws Exception
    {
        NmsGameState s = startedGame(4);
        int seat = s.getTurnSeat();
        int next = nextAlive(s, seat);
        NmsPlayerState victim = s.getPlayers().get(next);
        NmsPlayerState inheritor = s.getPlayers().get(NmsSupport.nextAlive(s, next));
        // 构造黑桃 7 的背锅：旧规则（2~9）会扣 3 血，新规则（A~5）不触发
        NmsCard card = new NmsCard(99998L, NmsCardRegistry.BEI_GUO,
                com.lxq.cloud.module.game.nms.enums.NmsSuit.SPADE, 7);
        victim.getJudgeArea().add(card);
        s.getPlayers().forEach(p -> p.getHand().clear());
        int hpBefore = victim.getHp();
        engine.act(s, seat, NmsEngine.NmsActionReq.of("end"));
        assertEquals(hpBefore, victim.getHp(), "黑桃 7 不再触发背锅（新判定为 A~5，伤害降为 2）");
        assertTrue(inheritor.getJudgeArea().stream()
                        .anyMatch(item -> item.code().equals(NmsCardRegistry.BEI_GUO)),
                "背锅无论是否触发都转移至下家");
    }

    @Test
    void bossBotShouldSpendCompanyMoneyWhenRich()
    {
        NmsGameState s = startedGame(4);
        int bossSeat = s.getBossSeat();
        NmsPlayerState boss = s.getPlayers().get(bossSeat);
        s.setCompanyMoney(3000);
        s.setTurnSeat(bossSeat);
        boss.setBuyDrawUsed(0);
        boss.getSkills().add(new NmsSkillState(NmsSkillRegistry.GU_QUAN,
                NmsSkillRegistry.def(NmsSkillRegistry.GU_QUAN).level(), 0, 0, "0"));
        boss.getHand().clear();
        NmsEngine.NmsActionReq action = NmsBotBrain.decidePlay(s, bossSeat);
        assertEquals("buy_draw", action.action(), "公账充裕时老板机器人应先消费摸牌（避免公账只进不出）");
        // 已买过牌 → 转为发动股权激励
        boss.setBuyDrawUsed(1);
        action = NmsBotBrain.decidePlay(s, bossSeat);
        assertEquals("use_skill", action.action());
        assertEquals(NmsSkillRegistry.GU_QUAN, action.skillCode());
        // 公账不足 → 不花钱
        s.setCompanyMoney(1000);
        boss.setBuyDrawUsed(0);
        action = NmsBotBrain.decidePlay(s, bossSeat);
        assertNotEquals("buy_draw", action.action(), "公账低于门槛不得消费");
    }

    // ==================== 逐牌冒烟（2026-09-17 审计：每张可主动使用的牌都必须真的生效） ====================

    @Test
    void everyActiveCardShouldBePlayableAndResolve() throws Exception
    {
        // 基本/锦囊（主动打出）：code → 是否需要目标
        String[][] active = {
                {NmsCardRegistry.SHANG_QIANG, "target"}, {NmsCardRegistry.MO_YU, ""},
                {NmsCardRegistry.QING_JIA, ""}, {NmsCardRegistry.CHU_LAI_DAN_TIAO, "target"},
                {NmsCardRegistry.JIN_WAN_JIA_BAN, ""}, {NmsCardRegistry.GONG_ZUO_BU_BAO_HE, ""},
                {NmsCardRegistry.HUA_DA_BING, ""}, {NmsCardRegistry.QIANG_GONG, "target"},
                {NmsCardRegistry.SHUAI_GUO, "target"}, {NmsCardRegistry.JIE_DAO_SHA_REN, "target2"},
                {NmsCardRegistry.DAI_XIN_LA_SHI, ""}, {NmsCardRegistry.HUI_YI_DUI_QI, "target"},
                {NmsCardRegistry.TIAO_XIU, "target"}, {NmsCardRegistry.BO_HUI_SHEN_PI, "target"},
                {NmsCardRegistry.BEI_GUO, "target"}
        };
        for (String[] row : active)
        {
            String code = row[0];
            String targetKind = row[1];
            NmsGameState s = startedGame(4);
            int seat = s.getTurnSeat();
            NmsPlayerState me = s.getPlayers().get(seat);
            me.setHp(2); // 摸鱼/请假需要未满血
            NmsCard card = ensureInHand(s, me, code);
            engine.drain(s);
            Integer targetSeat = null;
            Integer targetSeatB = null;
            if ("target".equals(targetKind))
            {
                targetSeat = nextAlive(s, seat);
            }
            if (NmsCardRegistry.SHUAI_GUO.equals(code))
            {
                // 甩锅：目标需有可拆的牌
                s.getPlayers().get(targetSeat).getHand()
                        .add(s.getDrawPile().remove(s.getDrawPile().size() - 1));
            }
            if ("target2".equals(targetKind))
            {
                // 借刀杀人：target=持武器者（真给一把钉钉，范围 2 才够到受害者），targetSeatB=受害者
                targetSeat = nextAlive(s, seat);
                NmsPlayerState holder = s.getPlayers().get(targetSeat);
                holder.setWeapon(takeFromPiles(s, NmsCardRegistry.DING_DING, item -> true));
                targetSeatB = NmsSupport.nextAlive(s, targetSeat);
            }
            final String c = code;
            final Integer t = targetSeat;
            final Integer tb = targetSeatB;
            engine.act(s, seat, new NmsEngine.NmsActionReq("play_card", List.of(card.uid()), t, tb,
                    null, null, null));
            settleToPlayAsk(s);
            assertNotNull(s.getAsk() == null ? (s.isFinished() ? "done" : null) : "ask",
                    c + " 出牌后应处于可继续推进的状态（不应卡死）");
        }
    }

    @Test
    void everyEquipmentCardShouldEquipToItsSlot() throws Exception
    {
        String[] equips = {NmsCardRegistry.DING_DING, NmsCardRegistry.QIYE_WEI_XIN, NmsCardRegistry.FEI_SHU,
                NmsCardRegistry.ZHOU_BAO, NmsCardRegistry.OKR, NmsCardRegistry.KPI,
                NmsCardRegistry.JIU_9_6, NmsCardRegistry.JING_YE_XIE_YI,
                NmsCardRegistry.GONG_WEI_GE_BAN, NmsCardRegistry.MO_YU_HU_DUN,
                NmsCardRegistry.LI_ZHI_ZHENG_MING, NmsCardRegistry.BBA, NmsCardRegistry.DI_TIE};
        for (String code : equips)
        {
            NmsGameState s = startedGame(4);
            int seat = s.getTurnSeat();
            NmsPlayerState me = s.getPlayers().get(seat);
            NmsCard card = ensureInHand(s, me, code);
            engine.drain(s);
            engine.act(s, seat, new NmsEngine.NmsActionReq("play_card", List.of(card.uid()),
                    null, null, null, null, null));
            settleToPlayAsk(s);
            boolean equipped = me.equipmentOf(code) != null;
            assertTrue(equipped, code + " 应装备到对应槽位（当前武器=" + me.getWeapon()
                    + " 防具=" + me.getArmor() + " 防御马=" + me.getHorseDef()
                    + " 进攻马=" + me.getHorseAtk() + "）");
        }
    }

    @Test
    void responseOnlyCardsShouldBeRejectedInPlayPhase() throws Exception
    {
        for (String code : List.of(NmsCardRegistry.WU_SUO, NmsCardRegistry.YI_DU_BU_HUI))
        {
            NmsGameState s = startedGame(4);
            int seat = s.getTurnSeat();
            NmsCard card = giveHand(s, s.getPlayers().get(seat), code);
            engine.drain(s);
            assertThrows(ServiceException.class, () -> engine.act(s, seat,
                            new NmsEngine.NmsActionReq("play_card", List.of(card.uid()),
                                    nextAlive(s, seat), null, null, null, null)),
                    code + " 是响应牌，主动使用应被拒绝（前端不该给出牌入口）");
        }
    }

    // ==================== 技能冒烟（2026-09-17 审计：锁定技与主动技都必须真的生效） ====================

    @Test
    void passiveSkillsShouldTakeEffect() throws Exception
    {
        NmsGameState s = startedGame(4);
        NmsPlayerState staff = null;
        for (NmsPlayerState p : s.getPlayers())
        {
            if (!p.isBoss())
            {
                staff = p;
                break;
            }
        }
        NmsPlayerState boss = s.getPlayers().get(s.getBossSeat());
        int baseLimit = NmsSupport.handLimit(s, staff);
        int baseDistance = NmsSupport.distance(s, boss.getSeat(), staff.getSeat());
        addSkill(staff, NmsSkillRegistry.LAO_YOU_TIAO);
        addSkill(staff, NmsSkillRegistry.GUAN_XI_HU);
        assertEquals(baseLimit + 1, NmsSupport.handLimit(s, staff), "老油条：手牌上限 +1");
        assertEquals(baseDistance + 1, NmsSupport.distance(s, boss.getSeat(), staff.getSeat()),
                "关系户：他人计算与你的距离 +1");
        addSkill(staff, NmsSkillRegistry.JING_SHEN_GU_DONG);
        assertEquals(baseLimit + 2, NmsSupport.handLimit(s, staff), "精神股东（老板存活）：手牌上限再 +1");
        // 卷王：摸牌阶段多摸 1 张（摸牌发生在回合开始，故技能挂给"下一位玩家"）
        NmsGameState s2 = startedGame(4);
        int current = s2.getTurnSeat();
        NmsPlayerState lucky = s2.getPlayers().get(NmsSupport.nextAlive(s2, current));
        s2.getPlayers().forEach(p -> p.getHand().clear());
        addSkill(lucky, NmsSkillRegistry.JUAN_WANG);
        engine.act(s2, current, NmsEngine.NmsActionReq.of("end"));
        assertEquals(3, lucky.getHand().size(), "卷王：摸牌阶段摸 3 张（基础 2 +1）");
        // 数据造假：拼点点数 +2
        assertTrue(NmsSupport.duelRank(s, staff, new NmsCard(1L, NmsCardRegistry.SHANG_QIANG,
                com.lxq.cloud.module.game.nms.enums.NmsSuit.SPADE, 5)) >= 5);
        addSkill(staff, NmsSkillRegistry.SHU_JU);
        assertEquals(7, NmsSupport.duelRank(s, staff, new NmsCard(1L, NmsCardRegistry.SHANG_QIANG,
                com.lxq.cloud.module.game.nms.enums.NmsSuit.SPADE, 5)), "数据造假：拼点 +2");
    }

    @Test
    void activeSkillsShouldTakeEffect() throws Exception
    {
        // 老板技能：股权激励（公账 -1000、目标摸 2）
        NmsGameState s = startedGame(4);
        NmsPlayerState boss = s.getPlayers().get(s.getBossSeat());
        s.setTurnSeat(s.getBossSeat());
        s.setPhase(NmsPhase.PLAY);
        s.setAsk(new NmsInterop.NmsAsk(NmsAskKind.PLAY, s.getBossSeat(), 0L, NmsSupport.obj()));
        addSkill(boss, NmsSkillRegistry.GU_QUAN);
        int target = NmsSupport.nextAlive(s, s.getBossSeat());
        int companyBefore = s.getCompanyMoney();
        int handBefore = s.getPlayers().get(target).getHand().size();
        engine.act(s, s.getBossSeat(), new NmsEngine.NmsActionReq("use_skill", null, target,
                null, NmsSkillRegistry.GU_QUAN, null, null));
        assertEquals(companyBefore - 1000, s.getCompanyMoney(), "股权激励：公账支付 1000");
        assertTrue(s.getPlayers().get(target).getHand().size() >= handBefore + 2, "目标摸 2 张");

        // 老板技能：空降高管（弃 2 张视为攻击）
        NmsGameState s2 = startedGame(4);
        NmsPlayerState boss2 = s2.getPlayers().get(s2.getBossSeat());
        s2.setTurnSeat(s2.getBossSeat());
        s2.setAsk(new NmsInterop.NmsAsk(NmsAskKind.PLAY, s2.getBossSeat(), 0L, NmsSupport.obj()));
        s2.setPhase(NmsPhase.PLAY);
        addSkill(boss2, NmsSkillRegistry.KONG_JIANG);
        while (boss2.getHand().size() < 2)
        {
            boss2.getHand().add(s2.getDrawPile().remove(s2.getDrawPile().size() - 1));
        }
        int victim = NmsSupport.nextAlive(s2, s2.getBossSeat());
        s2.getPlayers().get(victim).getHand().clear();
        int bossHandBefore = boss2.getHand().size();
        engine.act(s2, s2.getBossSeat(), new NmsEngine.NmsActionReq("use_skill",
                List.of(boss2.getHand().get(0).uid(), boss2.getHand().get(1).uid()), victim,
                null, NmsSkillRegistry.KONG_JIANG, null, null));
        settleToPlayAsk(s2);
        assertEquals(bossHandBefore - 2, boss2.getHand().size(),
                "空降高管：弃 2 张（攻击伤害走 DODGE 确认链，此处只验代价与流程不卡死）");

        // 员工高级技：离职威胁（公账取 1000 并摸 1）
        NmsGameState s3 = startedGame(4);
        NmsPlayerState staff = s3.getPlayers().stream().filter(p -> !p.isBoss()).findFirst().orElseThrow();
        s3.setTurnSeat(staff.getSeat());
        s3.setAsk(new NmsInterop.NmsAsk(NmsAskKind.PLAY, staff.getSeat(), 0L, NmsSupport.obj()));
        s3.setPhase(NmsPhase.PLAY);
        staff.setHp(2);
        addSkill(staff, NmsSkillRegistry.LI_ZHI_WEI_XIE);
        int moneyBefore = staff.getMoney();
        engine.act(s3, staff.getSeat(),
                new NmsEngine.NmsActionReq("use_skill", null, null, null,
                        NmsSkillRegistry.LI_ZHI_WEI_XIE, null, null));
        assertEquals(moneyBefore + 1000, staff.getMoney(), "离职威胁：从公账取 1000 元");
    }

    /** 直接挂技能（跳过选卡，聚焦钩子验证） */
    private void addSkill(NmsPlayerState p, String code)
    {
        if (!p.hasSkill(code))
        {
            p.getSkills().add(new NmsSkillState(code, NmsSkillRegistry.def(code).level(), 0, 0, "0"));
        }
    }

    // ==================== 序列化（快照持久化口径） ====================

    @Test
    void stateShouldSurviveJsonRoundTripWithPendingAsk() throws Exception
    {
        NmsGameState s = startedGame(4);
        int seat = s.getTurnSeat();
        NmsPlayerState me = s.getPlayers().get(seat);
        NmsCard attack = giveHand(s, me, NmsCardRegistry.SHANG_QIANG);
        int target = nextAlive(s, seat);
        s.getPlayers().get(target).getHand().clear();
        engine.drain(s);
        engine.act(s, seat, new NmsEngine.NmsActionReq("play_card", List.of(attack.uid()),
                target, null, null, null, null));
        assertEquals(NmsAskKind.DODGE.name(), s.getAsk().getKind());
        ObjectMapper mapper = new ObjectMapper();
        String json = mapper.writeValueAsString(s);
        NmsGameState restored = mapper.readValue(json, NmsGameState.class);
        assertNotNull(restored.getAsk());
        assertEquals(NmsAskKind.DODGE.name(), restored.getAsk().getKind());
        assertEquals(s.getRound(), restored.getRound());
        assertEquals(s.getPlayers().size(), restored.getPlayers().size());
        assertEquals(s.getPlayers().get(target).getHp(), restored.getPlayers().get(target).getHp());
        // 恢复后可继续：超时默认处理推进攻击链
        NmsEngine engine2 = new NmsEngine(new NmsEngine.NmsGameConfig(30, 60));
        engine2.onTimeout(restored);
        assertEquals(3, restored.getPlayers().get(target).getHp(), "恢复现场后攻击应命中");
    }

    // ==================== 工具 ====================

    private NmsGameState newGame(int players)
    {
        List<NmsEngine.NmsSeatInit> inits = new ArrayList<>();
        for (int i = 0; i < players; i++)
        {
            // 0 号位留作真人（收集制询问保持挂起，测试可控）
            inits.add(new NmsEngine.NmsSeatInit(i == 0 ? 100L : -(i + 1), i != 0, "NORMAL"));
        }
        return engine.newGame(1L, inits, "NORMAL");
    }

    /** 开局并完成选卡，推进到老板 PLAY 询问（摘除技能——锁定技会影响距离/计数类断言） */
    private NmsGameState startedGame(int players)
    {
        NmsGameState s = newGame(players);
        submitAllSkillPicks(s);
        s.getPlayers().forEach(p -> p.getSkills().clear());
        return s;
    }

    private void submitAllSkillPicks(NmsGameState s)
    {
        while (s.getCollect() != null && !s.getCollect().getPending().isEmpty())
        {
            int seat = s.getCollect().getPending().get(0);
            String code = s.getCollect().getCtx().path("offers").path(String.valueOf(seat))
                    .get(0).asText();
            engine.reply(s, seat, new NmsEngine.NmsReplyReq("yes", null, null, code, null));
        }
        engine.drain(s);
    }

    private int nextAlive(NmsGameState s, int seat)
    {
        return NmsSupport.nextAlive(s, seat);
    }

    /** 从牌堆抽一张指定编码塞进手牌（保持牌数守恒） */
    private NmsCard giveHand(NmsGameState s, NmsPlayerState p, String code)
    {
        List<NmsCard> pool = new ArrayList<>(s.getDrawPile());
        pool.addAll(s.getDiscardPile());
        for (NmsCard card : pool)
        {
            if (card.code().equals(code))
            {
                if (s.getDrawPile().contains(card))
                {
                    s.getDrawPile().remove(card);
                }
                else
                {
                    s.getDiscardPile().remove(card);
                }
                p.getHand().add(card);
                return card;
            }
        }
        // 牌堆没有（可能都在手里）：先弃一张该编码手牌再取回
        for (NmsPlayerState other : s.getPlayers())
        {
            for (NmsCard card : other.getHand())
            {
                if (card.code().equals(code) && other.getSeat() != p.getSeat())
                {
                    other.getHand().remove(card);
                    p.getHand().add(card);
                    return card;
                }
            }
        }
        throw new IllegalStateException("找不到 " + code + " 可用");
    }

    /** 保证目标牌在指定玩家手里：开局手牌已含则直接复用，否则从牌堆/弃牌堆调取 */
    private NmsCard ensureInHand(NmsGameState s, NmsPlayerState p, String code)
    {
        NmsCard mine = p.getHand().stream().filter(card -> card.code().equals(code)).findFirst()
                .orElse(null);
        return mine != null ? mine : giveHand(s, p, code);
    }

    /** 从牌堆/弃牌堆取出一张符合条件的指定编码牌（保持牌守恒；找不到抛异常） */
    private NmsCard takeFromPiles(NmsGameState s, String code, java.util.function.Predicate<NmsCard> filter)
    {
        for (NmsCard card : new ArrayList<>(s.getDrawPile()))
        {
            if (card.code().equals(code) && filter.test(card))
            {
                s.getDrawPile().remove(card);
                return card;
            }
        }
        for (NmsCard card : new ArrayList<>(s.getDiscardPile()))
        {
            if (card.code().equals(code) && filter.test(card))
            {
                s.getDiscardPile().remove(card);
                return card;
            }
        }
        for (NmsPlayerState p : s.getPlayers())
        {
            for (NmsCard card : new ArrayList<>(p.getHand()))
            {
                if (card.code().equals(code) && filter.test(card))
                {
                    p.getHand().remove(card);
                    return card;
                }
            }
        }
        throw new IllegalStateException("牌堆/弃牌堆/手牌都找不到 " + code);
    }

    /** 推进询问链直到回到 PLAY 询问或终局（无人应答 → 超时默认） */
    private void settleToPlayAsk(NmsGameState s)
    {
        int guard = 0;
        while (!s.isFinished() && guard++ < 200)
        {
            if (s.getAsk() == null)
            {
                engine.drain(s);
                if (s.getAsk() == null)
                {
                    return;
                }
            }
            if (NmsAskKind.PLAY.name().equals(s.getAsk().getKind()))
            {
                return;
            }
            engine.onTimeout(s);
        }
    }

    /** 消费当前玩家的一个完整回合（结束出牌→弃牌→阶段推进），停在下一位玩家的 PLAY 询问或终局 */
    private void endOneTurn(NmsGameState s)
    {
        int seat = s.getAsk().getSeat();
        engine.act(s, seat, NmsEngine.NmsActionReq.of("end"));
        int guard = 0;
        while (!s.isFinished() && guard++ < 100)
        {
            if (s.getAsk() != null && NmsAskKind.PLAY.name().equals(s.getAsk().getKind())
                    && s.getAsk().getSeat() != seat)
            {
                return;
            }
            if (s.getAsk() != null || s.getCollect() != null)
            {
                engine.onTimeout(s);
                continue;
            }
            engine.drain(s);
        }
    }

    /** 反射调用私有 checkWin（保持引擎对外 API 面最小） */
    private boolean invokeCheckWin(NmsGameState s) throws Exception
    {
        java.lang.reflect.Method m = NmsEngine.class.getDeclaredMethod("checkWin", NmsGameState.class);
        m.setAccessible(true);
        return (boolean) m.invoke(engine, s);
    }

    private void invokeCheckBankrupt(NmsGameState s) throws Exception
    {
        java.lang.reflect.Method m = NmsEngine.class.getDeclaredMethod("checkBossBankrupt",
                NmsGameState.class);
        m.setAccessible(true);
        m.invoke(engine, s);
    }

    /** 反射调用私有 doVoteResolve2（模拟计票结果直接进入结算段） */
    private void invokeVoteResolve2(NmsGameState s, com.fasterxml.jackson.databind.node.ObjectNode ctx)
            throws Exception
    {
        java.lang.reflect.Method m = NmsEngine.class.getDeclaredMethod("doVoteResolve2", NmsGameState.class,
                com.fasterxml.jackson.databind.JsonNode.class);
        m.setAccessible(true);
        m.invoke(engine, s, ctx);
    }
}
