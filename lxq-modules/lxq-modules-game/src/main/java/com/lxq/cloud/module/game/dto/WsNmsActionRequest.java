package com.lxq.cloud.module.game.dto;

import lombok.Data;

import java.util.List;

/**
 * 牛马杀 WS 动作帧载荷（kind=act 走出牌动作，kind=reply 走应答/收集提交）。
 *
 * @author lxq
 */
@Data
public class WsNmsActionRequest
{
    private Long roomId;

    /** act=出牌动作 reply=询问应答 */
    private String kind;

    private String action;

    private String choice;

    private List<Long> cardUids;

    private Integer targetSeat;

    private Integer targetSeatB;

    private Integer payloadSeat;

    private String skillCode;

    private String slot;

    private Integer money;
}
