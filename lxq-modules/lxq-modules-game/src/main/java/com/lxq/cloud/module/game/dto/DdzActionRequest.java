package com.lxq.cloud.module.game.dto;

import lombok.Data;

import java.util.List;

/**
 * 斗地主对局动作请求（REST 备用通道；主通道为 WS ddz_action 帧，字段同构）。
 *
 * @author lxq
 */
@Data
public class DdzActionRequest
{
    /** 动作：bid=叫分 / play=出牌 / pass=过牌 */
    private String action;

    /** bid：叫分（0=不叫 1/2/3） */
    private Integer bidScore;

    /** play：牌 ID 数组 */
    private List<Integer> cards;
}
