package com.lxq.cloud.module.game.mahjong.engine;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * 公开对局日志（环形；不含任何隐藏信息——摸牌只记"摸了一张牌"）。
 *
 * @author lxq
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class MahjongLog implements Serializable
{
    private static final long serialVersionUID = 1L;

    /** 房间内递增序号（前端 :key） */
    private int no;

    /** 相关座位（系统=-1） */
    private int seat;

    private String text;
}
