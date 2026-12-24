package com.lxq.cloud.module.im.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 管理端会话审计行：双方用户 + 最后消息摘要 + 消息数。
 *
 * @author lxq
 */
@Data
public class ImMonitorConversationVO
{
    private Long conversationId;

    private Long userAId;

    private String userANickName;

    private String userAUserName;

    private String userAAvatar;

    private Long userBId;

    private String userBNickName;

    private String userBUserName;

    private String userBAvatar;

    private Long lastMessageId;

    private String lastMessageContent;

    /** 最后一条消息类型（1文字 2图片 3语音），用于列表预览 [图片]/[语音] */
    private Integer lastMessageType;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss.SSS")
    private LocalDateTime lastMessageTime;

    /** 会话内未删除消息总数（子查询统计） */
    private Long messageCount;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss.SSS")
    private LocalDateTime createTime;
}
