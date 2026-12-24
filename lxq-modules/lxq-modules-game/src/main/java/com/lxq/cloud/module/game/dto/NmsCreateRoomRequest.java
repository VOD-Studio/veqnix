package com.lxq.cloud.module.game.dto;

import lombok.Data;

import java.util.List;

/**
 * 牛马杀创建房间请求。
 *
 * @author lxq
 */
@Data
public class NmsCreateRoomRequest
{
    /** 人数模式（4~8） */
    private Integer playerMode;

    /** 机器人难度（SIMPLE/NORMAL/HARD，默认 NORMAL） */
    private String botLevel;

    /** 创建即机器人补满开局（1 人 + N 机器人单开一桌） */
    private Boolean withBots;

    /** 谁能加入（PUBLIC 所有人 / FRIEND 房主的好友 / CODE 凭房间号，默认 PUBLIC） */
    private String accessMode;
}
