package com.lxq.cloud.module.game.dto;

import com.lxq.cloud.module.game.mahjong.enums.MahjongMeldKind;
import lombok.Data;

/**
 * 麻将 WS 动作帧载荷（mahjong_action）。
 *
 * @author lxq
 */
@Data
public class WsMahjongActionRequest
{
    private Long roomId;

    private String action;

    private String tile;

    private MahjongMeldKind gangKind;
}
