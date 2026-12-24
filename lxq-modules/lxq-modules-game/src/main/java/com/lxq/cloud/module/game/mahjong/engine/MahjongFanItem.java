package com.lxq.cloud.module.game.mahjong.engine;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * 结算番型条目（番值已按 RuleConfig 解析）。
 *
 * @author lxq
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class MahjongFanItem implements Serializable
{
    private static final long serialVersionUID = 1L;

    /** MahjongFan 名称 */
    private String code;

    private String name;

    private int fan;
}
