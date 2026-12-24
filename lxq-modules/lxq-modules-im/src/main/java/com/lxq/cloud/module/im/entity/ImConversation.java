package com.lxq.cloud.module.im.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 一对一会话实体。
 *
 * @author lxq
 */
@Data
@TableName("im_conversation")
public class ImConversation implements Serializable
{
    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userAId;

    private Long userBId;

    private Long lastMessageId;

    private LocalDateTime lastMessageTime;

    private Integer userAUnreadCount;

    private Integer userBUnreadCount;

    private String status;

    private String delFlag;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
