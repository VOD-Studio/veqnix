package com.lxq.cloud.module.im.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.lxq.cloud.module.im.group.vo.ImMentionVO;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 管理端消息审计行：消息本体 + 发送者展示信息。
 *
 * @author lxq
 */
@Data
public class ImMonitorMessageVO
{
    private Long msgId;

    private Long conversationId;

    private Long senderId;

    private String senderNickName;

    private String senderAvatar;

    private Long receiverId;

    private String content;

    /** 消息类型（1文字 2图片 3语音），媒体 content 为 JSON */
    private Integer msgType;

    /** @提及快照（群消息专有；单聊恒为空列表）——审计页文字气泡高亮 @昵称 用 */
    private List<ImMentionVO> mentionList = List.of();

    /** SQL 原始 mention_json 串（service 层解析进 mentionList，不出参） */
    @JsonIgnore
    private String mentionJson;

    /** 消息状态（0已发送 1已送达 2已读） */
    private Integer msgStatus;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss.SSS")
    private LocalDateTime sendTime;
}
