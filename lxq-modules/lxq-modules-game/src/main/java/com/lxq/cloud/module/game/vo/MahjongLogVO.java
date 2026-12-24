package com.lxq.cloud.module.game.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * 公开对局日志视图。
 *
 * @author lxq
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class MahjongLogVO implements Serializable
{
    private static final long serialVersionUID = 1L;

    private Integer no;

    private Integer seat;

    private String nickName;

    private String text;
}
