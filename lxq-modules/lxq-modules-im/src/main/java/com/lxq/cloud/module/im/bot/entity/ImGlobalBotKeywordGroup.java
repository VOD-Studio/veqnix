package com.lxq.cloud.module.im.bot.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 全局机器人关键词触发分组。
 */
@Data
@TableName("im_global_bot_keyword_group")
public class ImGlobalBotKeywordGroup
{
    @TableId(type = IdType.AUTO)
    private Long id;

    private String groupCode;

    private String groupName;

    /** opinion / question_or_discuss / high_priority / direct_judge */
    private String responsePolicy;

    /** JSON 字符串数组 */
    private String keywordsJson;

    private Boolean enabled;

    private Integer sortOrder;

    private Long updatedBy;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
