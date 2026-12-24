package com.lxq.cloud.module.im.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.lxq.cloud.module.im.entity.ImMessageFavorite;
import lombok.Data;

import java.time.LocalDateTime;

/** 消息收藏快照，不暴露账户所有者字段。 */
@Data
public class ImMessageFavoriteVO
{
    private Long id;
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

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss.SSS")
    private LocalDateTime sendTime;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss.SSS")
    private LocalDateTime createTime;

    public static ImMessageFavoriteVO from(ImMessageFavorite favorite)
    {
        ImMessageFavoriteVO view = new ImMessageFavoriteVO();
        view.setId(favorite.getId());
        view.setSourceType(favorite.getSourceType());
        view.setConversationId(favorite.getConversationId());
        view.setGroupId(favorite.getGroupId());
        view.setPeerUserId(favorite.getPeerUserId());
        view.setMessageId(favorite.getMessageId());
        view.setMsgType(favorite.getMsgType());
        view.setContent(favorite.getContent());
        view.setSenderId(favorite.getSenderId());
        view.setSenderName(favorite.getSenderName());
        view.setSenderAvatar(favorite.getSenderAvatar());
        view.setConversationName(favorite.getConversationName());
        view.setSendTime(favorite.getSendTime());
        view.setCreateTime(favorite.getCreateTime());
        return view;
    }
}
