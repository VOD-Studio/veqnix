package com.lxq.cloud.module.game.vo;

import lombok.Data;

import java.io.Serializable;
import java.util.List;

/**
 * 斗地主再来一局结果（全员确认后自动建新房同座次重发牌）。
 *
 * @author lxq
 */
@Data
public class DdzRematchVO implements Serializable
{
    private static final long serialVersionUID = 1L;

    private Long roomId;

    /** 全部座位 */
    private List<Integer> allSeats;

    /** 已确认再来一局的座位 */
    private List<Integer> confirmedSeats;

    /** 新房间ID（全员确认后非空；前端跳转） */
    private Long newRoomId;
}
