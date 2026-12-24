package com.lxq.cloud.module.game.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 斗地主房间聊天消息实体（27 号脚本；对局内文字聊天，独立于 IM 体系与 game_room_message 存放——
 * room_id 属斗地主房间，避免与 game_room 自增 ID 混用）。
 *
 * @author lxq
 */
@Data
@TableName("game_ddz_room_message")
public class GameDdzRoomMessage implements Serializable
{
    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long roomId;

    /** 发送者用户ID（入座成员与终局后查看者） */
    private Long senderId;

    /** 消息内容（纯文本 1~500 字符） */
    private String content;

    private LocalDateTime createTime;
}
