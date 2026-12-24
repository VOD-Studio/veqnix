package com.lxq.cloud.module.im.group.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/** 当前成员可见的群内置顶消息，撤回后仅保留占位。 */
@Data
public class ImGroupPinnedMessageVO
{
    private Long id;
    private Long groupId;
    private Long messageId;
    private Integer msgType;
    private String content;
    @JsonIgnore
    private String mentionJson;

    private List<ImMentionVO> mentionList = List.of();

    private Long senderId;
    private String senderNickName;
    private String senderAvatar;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss.SSS")
    private LocalDateTime sendTime;

    private Long pinnedBy;
    private String pinnedByName;
    private String pinnedByAvatar;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss.SSS")
    private LocalDateTime pinnedAt;

    private boolean revoked;
}
