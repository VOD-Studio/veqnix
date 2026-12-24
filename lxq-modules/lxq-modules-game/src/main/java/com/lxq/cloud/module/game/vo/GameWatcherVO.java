package com.lxq.cloud.module.game.vo;

import lombok.Data;

/**
 * 房间观战者出参（房间页左栏观战名单，实时由 watch.ack 帧驱动刷新）。
 *
 * @author lxq
 */
@Data
public class GameWatcherVO
{
    private Long userId;

    private String userName;

    private String nickName;

    private String avatar;
}
