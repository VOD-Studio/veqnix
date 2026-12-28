package com.lxq.cloud.module.im.bot.entity;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 全局机器人群级例外（禁用或降频仅响应直@）。
 */
@Data
@TableName("im_global_bot_group_override")
public class ImGlobalBotGroupOverride
{
    @TableId
    private Long groupId;

    /** disabled / explicit_only */
    private String overrideMode;

    private String remark;

    private Long updatedBy;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
