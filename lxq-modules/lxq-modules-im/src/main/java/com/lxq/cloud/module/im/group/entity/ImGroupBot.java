package com.lxq.cloud.module.im.group.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 群聊虚拟 AI 机器人配置（每群一条，按群自定义昵称、头像与启停）。
 */
@Data
@TableName("im_group_bot")
public class ImGroupBot
{
    @TableId(value = "group_id", type = IdType.INPUT)
    private Long groupId;

    private Boolean enabled;

    private String botName;

    private String botAvatar;

    private Long updatedBy;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
