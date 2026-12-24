package com.lxq.cloud.module.game.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.List;

/**
 * 牛马杀桌面出牌记录行（公开信息：打出/使用的牌即上桌，全员可见；
 * 前端房间页中央出牌区渲染"大家最近出的牌"）。
 *
 * @author lxq
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class NmsTablePlayVO implements Serializable
{
    private static final long serialVersionUID = 1L;

    private Long no;

    /** 出牌时所在轮次（前端只展示与当前轮次一致的行） */
    private Integer roundNo;

    /** 出牌座位 */
    private Integer seatNo;

    /** 本次打出/使用的牌（多为 1 张，空降高管/团队协作为 2 张） */
    private List<NmsCardVO> cards;

    /** 动作词（使用/装备/打出/拼点/反制/救援/反击…） */
    private String text;
}
