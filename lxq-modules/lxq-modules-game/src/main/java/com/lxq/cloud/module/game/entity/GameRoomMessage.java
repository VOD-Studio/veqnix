package com.lxq.cloud.module.game.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 对局内聊天消息实体（26 号脚本；对局双方与观战者均可发言，独立于 IM 体系存放）。
 *
 * @author lxq
 */
@Data
@TableName("game_room_message")
public class GameRoomMessage implements Serializable
{
    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long roomId;

    /** 发送者用户ID（进入房间即视为可发言：对局方/观战者/终局后查看者） */
    private Long senderId;

    /** 消息内容（纯文本 1~500 字符） */
    private String content;

    private LocalDateTime createTime;
}
