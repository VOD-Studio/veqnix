package com.lxq.cloud.module.im.group.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 群内置顶记录，不保存消息正文副本。 */
@Data
@TableName("im_group_pinned_message")
public class ImGroupPinnedMessage
{
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long groupId;
    private Long messageId;
    private Long pinnedBy;
    private LocalDateTime createTime;
}
