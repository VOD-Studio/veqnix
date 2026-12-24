package com.lxq.cloud.module.im.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 一对一文字消息实体。
 *
 * @author lxq
 */
@Data
@TableName("im_message")
public class ImMessage implements Serializable
{
    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.AUTO)
    private Long id;

    private String clientMsgId;

    private Long conversationId;

    private Long senderId;

    private Long receiverId;

    private String content;

    private Integer msgType;

    private Integer msgStatus;

    private String delFlag;

    private Boolean senderHidden;

    private Boolean receiverHidden;

    private LocalDateTime sendTime;

    private LocalDateTime updateTime;
}
