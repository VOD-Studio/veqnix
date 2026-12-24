package com.lxq.cloud.module.game.dto;

import lombok.Data;

/**
 * WS 上行落子帧 data（game_move；WS 不挂 jakarta 校验，handler 手判，与 im 同款）。
 *
 * @author lxq
 */
@Data
public class WsMoveRequest
{
    private Long roomId;

    private Integer x;

    private Integer y;
}
