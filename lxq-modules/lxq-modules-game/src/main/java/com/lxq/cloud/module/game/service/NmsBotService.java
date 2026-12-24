package com.lxq.cloud.module.game.service;

import com.lxq.cloud.module.game.nms.engine.NmsBotBrain;
import com.lxq.cloud.module.game.nms.engine.NmsEngine;
import com.lxq.cloud.module.game.nms.engine.NmsGameState;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 牛马杀机器人决策服务（决策脑为纯静态 {@link NmsBotBrain}，本服务只做注册装配——
 * 决策结果经与真人完全相同的 engine.act/reply 入口执行，严禁直改状态）。
 *
 * <p>难度：简单/普通/困难（评分噪声递减、防守倾向递增）；决策输入仅公开信息 +
 * 自己私有信息，引擎不向机器人泄露他人隐藏身份。
 *
 * @author lxq
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class NmsBotService
{
    private final NmsRoomService roomService;

    @PostConstruct
    public void register()
    {
        NmsRoomService.NmsBotServiceHolder.register(this::decide);
        log.info("牛马杀机器人决策器已注册");
    }

    /** 决策入口（服务层通过 Holder 回调；锁内串行调用） */
    private NmsRoomService.NmsBotDecision decide(NmsEngine engine, NmsGameState state, int seat)
    {
        // PLAY 询问走主动作决策；其余询问走应答决策
        if (state.getAsk() != null && state.getAsk().getSeat() == seat
                && !"PLAY".equals(state.getAsk().getKind()))
        {
            return new NmsRoomService.NmsBotDecision(true,
                    NmsBotBrain.decideReply(state, seat), null);
        }
        return new NmsRoomService.NmsBotDecision(false, null,
                NmsBotBrain.decidePlay(state, seat));
    }
}
