package com.lxq.cloud.module.game.dto;

import lombok.Data;

import java.util.List;

/**
 * 斗地主 WS 动作帧 data（ddz_action；与 REST 备用通道 DdzActionRequest 字段同构）。
 *
 * @author lxq
 */
@Data
public class WsDdzActionRequest
{
    private Long roomId;

    /** 动作：bid=叫分 / play=出牌 / pass=过牌 */
    private String action;

    /** bid：叫分（0=不叫 1/2/3） */
    private Integer bidScore;

    /** play：牌 ID 数组 */
    private List<Integer> cards;
}
