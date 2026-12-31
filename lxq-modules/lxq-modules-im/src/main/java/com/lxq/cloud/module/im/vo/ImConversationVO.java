package com.lxq.cloud.module.im.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 当前用户视角的会话摘要。
 *
 * @author lxq
 */
@Data
public class ImConversationVO
{
    private Long conversationId;

    private Long peerUserId;

    private String peerUserName;

    private String peerNickName;

    /** 当前用户为会话对方设置的备注；未设置时回退对方昵称。 */
    private String peerRemark;

    private String peerAvatar;

    private boolean online;

    private boolean away;

    private boolean peerBot;

    private Boolean qqBound = false;

    private Long lastMessageId;

    private Long lastSenderId;

    private String lastMessageContent;

    /** 最后一条消息类型（1文字 2图片 3语音），用于列表预览 [图片]/[语音] */
    private Integer lastMessageType;

    private Integer lastMessageStatus;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss.SSS")
    private LocalDateTime lastMessageTime;

    @JsonInclude(JsonInclude.Include.ALWAYS)
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss.SSS")
    private LocalDateTime pinnedAt;

    /** 本人是否开启免打扰；未读照常累计，只是不主动提醒。 */
    private boolean notifyMuted;

    private Integer unreadCount;
}
