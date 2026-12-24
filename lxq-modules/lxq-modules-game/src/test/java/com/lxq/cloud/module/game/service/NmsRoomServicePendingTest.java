package com.lxq.cloud.module.game.service;

import com.lxq.cloud.module.game.nms.engine.NmsGameState;
import com.lxq.cloud.module.game.nms.engine.NmsInterop;
import com.lxq.cloud.module.game.nms.engine.NmsSupport;
import com.lxq.cloud.module.game.nms.enums.NmsAskKind;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * 待动作座位解析回归（2026-09-17 事故：int/Integer 混合三元被整体提升为 int，
 * 无询问且无收集时 null 分支拆箱 NPE，把健康房间拖进定时器失败断路器）。
 *
 * @author lxq
 */
class NmsRoomServicePendingTest
{
    @Test
    void pendingSeatOfShouldReturnNullWhenNothingPending()
    {
        NmsGameState s = new NmsGameState();
        // 修复前：`ask != null ? ask.getSeat() : (… ? pending.get(0) : null)` 整体为 int，此处抛 NPE
        assertNull(NmsRoomService.pendingSeatOf(s), "无询问无收集应返回 null 而非拆箱异常");
    }

    @Test
    void pendingSeatOfShouldReturnNullForEmptyCollect()
    {
        NmsGameState s = new NmsGameState();
        NmsInterop.NmsCollect collect = new NmsInterop.NmsCollect();
        collect.setKind("VOTE");
        collect.setPending(new ArrayList<>());
        s.setCollect(collect);
        assertNull(NmsRoomService.pendingSeatOf(s), "待提交为空的收集不产生待动作座位");
    }

    @Test
    void pendingSeatOfShouldPreferAskSeat()
    {
        NmsGameState s = new NmsGameState();
        s.setAsk(new NmsInterop.NmsAsk(NmsAskKind.PLAY, 2, 0L, NmsSupport.obj()));
        NmsInterop.NmsCollect collect = new NmsInterop.NmsCollect();
        collect.setKind("VOTE");
        collect.setPending(new ArrayList<>(List.of(1)));
        s.setCollect(collect);
        assertEquals(2, NmsRoomService.pendingSeatOf(s), "单活跃询问优先于收集");
    }

    @Test
    void pendingSeatOfShouldReturnFirstUnsubmittedCollectSeat()
    {
        NmsGameState s = new NmsGameState();
        NmsInterop.NmsCollect collect = new NmsInterop.NmsCollect();
        collect.setKind("SKILL_PICK");
        collect.setPending(new ArrayList<>(List.of(1, 3)));
        s.setCollect(collect);
        assertEquals(1, NmsRoomService.pendingSeatOf(s), "收集中取首个未提交座位");
    }
}
