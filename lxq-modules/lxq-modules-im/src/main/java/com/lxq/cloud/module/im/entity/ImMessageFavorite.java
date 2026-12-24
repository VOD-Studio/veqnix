package com.lxq.cloud.module.im.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/** 本人收藏的消息快照，独立于来源会话存续。 */
@Data
@TableName("im_message_favorite")
public class ImMessageFavorite implements Serializable
{
    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    private Integer sourceType;
    private Long conversationId;
    private Long groupId;
    private Long peerUserId;
    private Long messageId;
    private Integer msgType;
    private String content;
    private Long senderId;
    private String senderName;
    private String senderAvatar;
    private String conversationName;
    private LocalDateTime sendTime;
    private LocalDateTime createTime;
}
