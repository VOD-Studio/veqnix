package com.lxq.cloud.module.game.werewolf.engine;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * 公开对局日志（环形；只写白天公告与公开发言，夜晚行动一律不入公开日志）。
 *
 * @author lxq
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class WerewolfLog implements Serializable
{
    private static final long serialVersionUID = 1L;

    /** 房间内递增序号（前端 :key） */
    private int no;

    /** 相关座位（系统=-1） */
    private int seat;

    private String text;
}
