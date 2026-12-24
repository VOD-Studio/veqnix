package com.lxq.cloud.module.game.vo;

import lombok.Data;

import java.io.Serializable;
import java.util.List;

/**
 * 牛马杀再来一局意愿看板（全员确认后自动建新房同座次）。
 *
 * @author lxq
 */
@Data
public class NmsRematchVO implements Serializable
{
    private static final long serialVersionUID = 1L;

    private Long roomId;

    private List<Integer> allSeats;

    private List<Integer> confirmedSeats;

    private Long newRoomId;
}
