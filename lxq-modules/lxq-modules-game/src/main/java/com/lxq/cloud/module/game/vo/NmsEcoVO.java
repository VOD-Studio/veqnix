package com.lxq.cloud.module.game.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * 牛马杀经济流水行（仅本人 + 公账条目对可见；审计口径与 GAME_RULE_ENGINE.md 对齐）。
 *
 * @author lxq
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class NmsEcoVO implements Serializable
{
    private static final long serialVersionUID = 1L;

    private Long no;

    /** 座位（-1=公司公账） */
    private Integer seat;

    private Integer before;

    private Integer change;

    private Integer after;

    private String reason;

    private Long at;
}
