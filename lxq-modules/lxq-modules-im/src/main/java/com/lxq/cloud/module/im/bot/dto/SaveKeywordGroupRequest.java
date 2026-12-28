package com.lxq.cloud.module.im.bot.dto;

import lombok.Data;

import java.util.List;

/**
 * 新增或编辑关键词分组请求。
 */
@Data
public class SaveKeywordGroupRequest
{
    private String groupCode;

    private String groupName;

    /** opinion / question_or_discuss / high_priority / direct_judge */
    private String responsePolicy;

    private List<String> keywords;

    private Boolean enabled;

    private Integer sortOrder;
}
