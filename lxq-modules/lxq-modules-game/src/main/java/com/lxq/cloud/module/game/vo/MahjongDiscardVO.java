package com.lxq.cloud.module.game.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * 弃牌视图。
 *
 * @author lxq
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class MahjongDiscardVO implements Serializable
{
    private static final long serialVersionUID = 1L;

    private String tile;

    private Boolean claimed;

    private Boolean tsumogiri;
}
