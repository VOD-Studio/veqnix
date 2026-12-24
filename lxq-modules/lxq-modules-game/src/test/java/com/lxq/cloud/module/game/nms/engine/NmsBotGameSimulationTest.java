package com.lxq.cloud.module.game.nms.engine;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.game.nms.card.NmsCard;
import com.lxq.cloud.module.game.nms.enums.NmsAskKind;
import com.lxq.cloud.module.game.nms.enums.NmsRole;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 牛马杀整局自动化模拟测试（机器人决策脑驱动 4~8 人局完整打完并结算）。
 *
 * <p>模拟口径：所有玩家都是机器人，轮到谁就用 NmsBotBrain 决策一次（与真人走完全相同的
 * engine.act/reply 入口）；超时直接按默认处理。断言：终局达成、牌守恒、身份配置完整、
 * 胜方阵营一致、快照可序列化恢复。
 *
 * @author lxq
 */
class NmsBotGameSimulationTest
{
    /** 单局安全上限（防引擎死循环的测试保险丝） */
    private static final int MAX_ACTIONS = 20000;

    @Test
    void fullGameShouldCompleteForEveryPlayerCount() throws Exception
    {
        for (int players = 4; players <= 8; players++)
        {
            simulateFullGame(players, 200L + players);
        }
    }

    @Test
    void repeatedSimulationsShouldAlwaysReachSettlement() throws Exception
    {
        for (int i = 0; i < 6; i++)
        {
            simulateFullGame(4 + i % 5, 900L + i);
        }
    }

    private void simulateFullGame(int players, long roomId) throws Exception
    {
        NmsEngine engine = new NmsEngine(new NmsEngine.NmsGameConfig(30, 60));
        List<NmsEngine.NmsSeatInit> inits = new ArrayList<>();
        for (int i = 0; i < players; i++)
        {
            inits.add(new NmsEngine.NmsSeatInit(-(i + 1), true, i % 2 == 0 ? "NORMAL" : "HARD"));
        }
        NmsGameState s = engine.newGame(roomId, inits, "NORMAL");
        ObjectMapper mapper = new ObjectMapper();
        int actions = 0;
        while (!s.isFinished() && actions++ < MAX_ACTIONS)
        {
            if (s.getCollect() != null && !s.getCollect().getPending().isEmpty())
            {
                // 收集期（选卡/投票）：机器人立即提交
                int seat = s.getCollect().getPending().get(0);
                if (NmsAskKind.SKILL_PICK.name().equals(s.getCollect().getKind()))
                {
                    String code = s.getCollect().getCtx().path("offers").path(String.valueOf(seat))
                            .get(0).asText();
                    engine.reply(s, seat, new NmsEngine.NmsReplyReq("yes", null, null, code, null));
                }
                else
                {
                    List<Integer> candidates = NmsSupport.alivePlayers(s).stream()
                            .map(NmsPlayerState::getSeat).filter(item -> item != seat).toList();
                    if (candidates.isEmpty())
                    {
                        engine.onTimeout(s);
                    }
                    else
                    {
                        engine.reply(s, seat, new NmsEngine.NmsReplyReq("yes", null,
                                candidates.get(s.getRandom().nextInt(candidates.size())), null, null));
                    }
                }
                continue;
            }
            if (s.getAsk() != null)
            {
                int seat = s.getAsk().getSeat();
                if (NmsAskKind.PLAY.name().equals(s.getAsk().getKind()))
                {
                    engine.act(s, seat, NmsBotBrain.decidePlay(s, seat));
                }
                else
                {
                    engine.reply(s, seat, NmsBotBrain.decideReply(s, seat));
                }
                continue;
            }
            // 队列推进兜底（理论不达：drain 空闲即挂 PLAY 询问）
            engine.drain(s);
            if (s.getAsk() == null && s.getCollect() == null && !s.isFinished())
            {
                engine.onTimeout(s);
            }
        }
        assertTrue(s.isFinished(), players + " 人局应在保险丝内终局（actions=" + actions + "）");
        assertTrue(actions < MAX_ACTIONS);
        assertNotNull(s.getResult(), players + " 人局必须有终局结果");
        assertTrue(Set.of("BOSS_WIN", "WORKER_WIN", "SPY_WIN").contains(s.getResult()));
        assertNotNull(s.getWinnerCamp());
        assertFalse(s.getWinnerSeats().isEmpty(), players + " 人局必须有胜方");
        // 死亡顺位不重复
        assertEquals(new HashSet<>(s.getDeathOrder()).size(), s.getDeathOrder().size());
        // 身份配置完整性
        int slaves = 0;
        int spies = 0;
        for (NmsPlayerState p : s.getPlayers())
        {
            if (p.getRole() == NmsRole.SLAVE_WORKER)
            {
                slaves++;
            }
            if (p.getRole() == NmsRole.SPY)
            {
                spies++;
            }
        }
        assertEquals(1, spies);
        assertTrue(slaves >= 1);
        // 牌守恒：牌堆 + 弃牌堆 + 手牌 + 装备 + 判定区 = 108
        int counted = s.getDrawPile().size() + s.getDiscardPile().size();
        for (NmsPlayerState p : s.getPlayers())
        {
            counted += p.getHand().size();
            counted += (p.getWeapon() == null ? 0 : 1) + (p.getArmor() == null ? 0 : 1)
                    + (p.getHorseDef() == null ? 0 : 1) + (p.getHorseAtk() == null ? 0 : 1);
            counted += p.getJudgeArea().size();
        }
        assertEquals(108, counted, players + " 人局牌必须守恒（不得复制/丢失）");
        // 胜方座位阵营一致
        for (int seat : s.getWinnerSeats())
        {
            assertEquals(s.getWinnerCamp(), s.getPlayers().get(seat).getRole().getCamp().name(),
                    "胜方座位阵营必须一致");
        }
        // 终局快照可序列化恢复
        String json = mapper.writeValueAsString(s);
        NmsGameState restored = mapper.readValue(json, NmsGameState.class);
        assertTrue(restored.isFinished());
        assertEquals(s.getResult(), restored.getResult());
        assertEquals(s.getPlayers().get(0).getRole(), restored.getPlayers().get(0).getRole());
    }
}
