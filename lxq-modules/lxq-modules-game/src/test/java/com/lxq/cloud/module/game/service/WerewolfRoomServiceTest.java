package com.lxq.cloud.module.game.service;

import com.lxq.cloud.module.game.vo.WerewolfMoveVO;
import com.lxq.cloud.module.game.werewolf.engine.WerewolfEngine;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class WerewolfRoomServiceTest
{
    @Test
    void nightActionDoesNotIdentifyTheActorInTheTimeline()
    {
        var move = new WerewolfMoveVO();
        move.setAction(WerewolfEngine.AUDIT_SEER);
        move.setSeatNo(2);
        move.setUserId(3L);
        move.setNickName("玩家");
        move.setAutoFlag(0);
        move.setDetailJson("{\"target\":1}");
        WerewolfRoomService.redactMoveFor(move, 2);
        assertEquals("{\"target\":1}", move.getDetailJson());
        WerewolfRoomService.redactMoveFor(move, 1);
        assertNull(move.getSeatNo());
        assertNull(move.getUserId());
        assertNull(move.getNickName());
        assertNull(move.getAutoFlag());
        assertEquals("{\"redacted\":true}", move.getDetailJson());
    }

    @Test
    void dawnDoesNotDiscloseDeathCauses()
    {
        var move = new WerewolfMoveVO();
        move.setAction(WerewolfEngine.AUDIT_DAWN);
        move.setDetailJson("{\"causes\":{\"1\":\"POISON\"}}");
        WerewolfRoomService.redactMoveFor(move, null);
        assertEquals("{\"redacted\":true}", move.getDetailJson());
    }
}
