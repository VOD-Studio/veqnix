package com.lxq.cloud.module.im.group.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 群详情展示对象。
 *
 * @author lxq
 */
@Data
public class ImGroupVO
{
    private Long groupId;

    private String groupName;

    private String groupAvatar;

    private Long ownerId;

    private Integer memberCount;

    /** 本人在群内的角色（1群主 2管理员 3普通成员） */
    private Integer myRole;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private ImGroupFederationVO federation;

    private String announcement;

    private Long announcementUpdatedBy;

    private String announcementUpdatedByName;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss.SSS")
    private LocalDateTime announcementUpdatedAt;

    private boolean announcementUnread;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss.SSS")
    private LocalDateTime createTime;
}
