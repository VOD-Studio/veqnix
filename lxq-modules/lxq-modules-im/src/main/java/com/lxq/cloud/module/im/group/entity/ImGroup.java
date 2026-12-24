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
 * IM 群聊会话实体。
 *
 * @author lxq
 */
@Data
@TableName("im_group")
public class ImGroup implements Serializable
{
    private static final long serialVersionUID = 1L;

    /** 群状态：正常 */
    public static final String STATUS_NORMAL = "0";

    /** 群状态：已解散（软删留痕，后台审计仍可查） */
    public static final String STATUS_DISSOLVED = "1";

    @TableId(type = IdType.AUTO)
    private Long id;

    private String groupName;

    /** 群头像相对路径（/file/statics/...），空串为未设置 */
    private String groupAvatar;

    private Long ownerId;

    /** 在群成员数冗余列，随成员变更在同一事务内维护 */
    private Integer memberCount;

    private Long lastMessageId;

    private LocalDateTime lastMessageTime;

    @TableField(updateStrategy = FieldStrategy.NEVER)
    private String announcement;

    @TableField(updateStrategy = FieldStrategy.NEVER)
    private Long announcementUpdatedBy;

    @TableField(updateStrategy = FieldStrategy.NEVER)
    private LocalDateTime announcementUpdatedAt;

    private String status;

    private String delFlag;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
