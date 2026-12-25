package com.lxq.cloud.module.im.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Data;

import java.time.LocalDateTime;

/** 跨会话搜索命中的一条消息，附带足够直接展示的会话与发送者信息。 */
@Data
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ImSearchHitVO
{
    /** 单聊会话ID，群聊为空 */
    private Long conversationId;

    /** 群ID（含跨站私聊），单聊为空 */
    private Long groupId;

    /** 单聊为对方备注或昵称，群聊为群名 */
    private String conversationName;

    private String conversationAvatar;

    private Long msgId;

    private Long senderId;

    /** 群内按备注、群昵称、平台昵称的顺序取值 */
    private String senderName;

    private Integer msgType;

    private String content;

    /** 命中的可读文字：正文、引用回复的正文、文件名、图片配文或卡片标题 */
    private String matchedText;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss.SSS")
    private LocalDateTime sendTime;
}
