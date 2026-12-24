package com.lxq.cloud.module.im.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/** 单聊与普通群消息的表情回应，跨站群消息的回应由联邦表保存。 */
@Data
@TableName("im_message_reaction")
public class ImMessageReaction implements Serializable
{
    private static final long serialVersionUID = 1L;

    /** 单聊消息，message_id 指向 im_message */
    public static final int SOURCE_DIRECT = 1;
    /** 群聊消息，message_id 指向 im_group_message（两表各自自增，不能混用） */
    public static final int SOURCE_GROUP = 2;

    @TableId(type = IdType.AUTO)
    private Long id;
    private Integer sourceType;
    private Long messageId;
    private Long userId;
    private String emoji;
    private LocalDateTime createTime;
}
