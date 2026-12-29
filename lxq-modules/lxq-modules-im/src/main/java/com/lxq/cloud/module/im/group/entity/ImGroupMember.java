package com.lxq.cloud.module.im.group.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * IM 群成员实体（含入群水位与已读水位）。
 *
 * @author lxq
 */
@Data
@TableName("im_group_member")
public class ImGroupMember implements Serializable
{
    private static final long serialVersionUID = 1L;

    /** 角色：群主 */
    public static final int ROLE_OWNER = 1;

    /** 角色：管理员 */
    public static final int ROLE_ADMIN = 2;

    /** 角色：普通成员 */
    public static final int ROLE_MEMBER = 3;

    /** 成员状态：在群 */
    public static final String STATUS_ACTIVE = "0";

    /** 成员状态：已退出/被移出（软删留痕，重新入群复活） */
    public static final String STATUS_LEFT = "1";

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long groupId;

    private Long userId;

    /** 角色（1群主 2管理员 3普通成员） */
    private Integer role;

    /** 入群水位：入群时刻群最后消息ID，本人仅可见 id 大于此值的消息 */
    private Long joinMessageId;

    /** 已读水位：本人已读到的最大消息ID */
    private Long lastReadMessageId;

    @TableField(updateStrategy = FieldStrategy.NEVER)
    private LocalDateTime announcementReadAt;

    private Integer unreadCount;

    /** 我在本群的昵称（空串为未设置，展示回退好友备注或平台昵称；2026-12-09 群协作） */
    private String groupNickname;

    /** 是否被禁言（禁言期间不能发群消息；群主/管理员可操作，见 ImGroupService 权限矩阵） */
    private Boolean muted;

    @TableField(updateStrategy = FieldStrategy.NEVER)
    private LocalDateTime federationMutedUntil;

    @TableField(updateStrategy = FieldStrategy.NEVER)
    private String muteReason;

    public Boolean getMuted()
    {
        return Boolean.TRUE.equals(muted) && (federationMutedUntil == null || federationMutedUntil.isAfter(LocalDateTime.now()));
    }

    private LocalDateTime joinTime;

    private String status;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
