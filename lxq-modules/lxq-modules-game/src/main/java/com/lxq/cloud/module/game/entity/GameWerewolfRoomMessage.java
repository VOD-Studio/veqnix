package com.lxq.cloud.module.game.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 狼人杀房间聊天（白天公共频道,1~500 字纯文本；狼频道夜间私聊走 WS 瞬态帧不入库）。
 *
 * @author lxq
 */
@Data
@TableName("game_werewolf_room_message")
public class GameWerewolfRoomMessage
{
    @TableId(type = IdType.AUTO)
    private Long id;

    private Long roomId;

    private Long senderId;

    private String content;

    private LocalDateTime createTime;
}
