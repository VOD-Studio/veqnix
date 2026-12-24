package com.lxq.cloud.module.game.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.List;

/**
 * 听牌提示条目：打出 discard 后听 waits（仅下发本人）。
 *
 * @author lxq
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class MahjongTingVO implements Serializable
{
    private static final long serialVersionUID = 1L;

    private String discard;

    private List<String> waits;
}
