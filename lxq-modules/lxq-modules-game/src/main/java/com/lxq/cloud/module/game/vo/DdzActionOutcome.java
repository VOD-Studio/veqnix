package com.lxq.cloud.module.game.vo;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 斗地主动作执行结果（service 返回给实时层的内部载体：按人视角快照 + 推送/调度所需元数据）。
 *
 * <p>推送目标在事务内快照（成员清单），事务提交后由 DdzRealtimeService 统一分发
 * （ddz.state / ddz.over / room.updated 帧 + 超时定时器重挂），REST/WS/超时三入口共用。
 *
 * @author lxq
 */
@Data
public class DdzActionOutcome
{
    private Long roomId;

    private String roomNo;

    /** 成员 userId → 个性化状态快照（手牌按人过滤） */
    private Map<Long, DdzStateVO> states = new LinkedHashMap<>();

    /** 房间成员清单（推送目标快照） */
    private List<Long> memberUserIds = new ArrayList<>();

    /** 结算明细（推 ddz.over；非终局为 null） */
    private DdzOverVO over;

    /** 新的动作截止时间（超时调度依据；null=房间无进行中动作，清定时器） */
    private LocalDateTime deadline;

    /** 房间事件（joined/left/accepted/rejected/canceled/aborted；推 room.updated） */
    private String eventAction;

    private Long actorUserId;

    /** 事件定向接收人（如邀请处理的告知对象=邀请人） */
    private Long notifyUserId;
}
