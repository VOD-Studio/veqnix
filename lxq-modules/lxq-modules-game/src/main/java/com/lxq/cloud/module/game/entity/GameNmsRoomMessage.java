package com.lxq.cloud.module.game.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 牛马杀房间聊天消息（对局内文字聊天，独立于 IM 体系与其他游戏房间消息表）。
 *
 * @author lxq
 */
@Data
@TableName("game_nms_room_message")
public class GameNmsRoomMessage
{
    @TableId(type = IdType.AUTO)
    private Long id;

    private Long roomId;

    private Long senderId;

    /** 消息内容（纯文本，1~500 字符） */
    private String content;

    private LocalDateTime createTime;
}
