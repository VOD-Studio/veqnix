package com.lxq.cloud.module.game.vo;

import lombok.Data;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/**
 * 再来一局状态（全员意愿确认；全员确认后自动建新房同座次）。
 *
 * @author lxq
 */
@Data
public class WerewolfRematchVO implements Serializable
{
    private static final long serialVersionUID = 1L;

    private Long roomId;

    private String roomNo;

    /** 已确认座位号 */
    private List<Integer> confirmedSeats = new ArrayList<>();

    /** 待确认座位号 */
    private List<Integer> pendingSeats = new ArrayList<>();

    /** 全员确认后的新房 id（前端收到后直接跳转） */
    private Long newRoomId;
}
