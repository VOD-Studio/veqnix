package com.lxq.cloud.module.im.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.lxq.cloud.module.im.entity.ImMessage;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 文字消息展示对象。
 *
 * @author lxq
 */
@Data
public class ImMessageVO
{
    private Long msgId;

    private String clientMsgId;

    private Long conversationId;

    private Long senderId;

    private Long receiverId;

    private String content;

    private Integer msgType;

    private Integer status;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss.SSS")
    private LocalDateTime sendTime;

    public static ImMessageVO from(ImMessage message)
    {
        ImMessageVO view = new ImMessageVO();
        view.setMsgId(message.getId());
        view.setClientMsgId(message.getClientMsgId());
        view.setConversationId(message.getConversationId());
        view.setSenderId(message.getSenderId());
        view.setReceiverId(message.getReceiverId());
        view.setContent(message.getContent());
        view.setMsgType(message.getMsgType());
        view.setStatus(message.getMsgStatus());
        view.setSendTime(message.getSendTime());
        return view;
    }
}
