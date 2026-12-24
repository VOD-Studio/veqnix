package com.lxq.cloud.module.game.vo;

import lombok.Data;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/**
 * 再来一局意愿看板。
 *
 * @author lxq
 */
@Data
public class MahjongRematchVO implements Serializable
{
    private static final long serialVersionUID = 1L;

    private Long roomId;

    private List<Integer> allSeats = new ArrayList<>();

    private List<Integer> confirmedSeats = new ArrayList<>();

    /** 全员确认后新房间 ID（前端跳转） */
    private Long newRoomId;
}
