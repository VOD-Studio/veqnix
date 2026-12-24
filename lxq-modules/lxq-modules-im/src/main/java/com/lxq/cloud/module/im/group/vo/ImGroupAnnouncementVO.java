package com.lxq.cloud.module.im.group.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.time.LocalDateTime;

/** 当前成员视角的群公告及已读状态。 */
@Data
public class ImGroupAnnouncementVO
{
    private Long groupId;
    private String content;
    private Long updatedBy;
    private String updatedByName;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss.SSS")
    private LocalDateTime updatedAt;

    private boolean unread;
    private boolean canEdit;
}
