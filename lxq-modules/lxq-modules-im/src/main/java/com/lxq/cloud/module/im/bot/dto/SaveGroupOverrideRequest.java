package com.lxq.cloud.module.im.bot.dto;

import lombok.Data;

/**
 * 保存群级例外配置请求（禁用或降频）。
 */
@Data
public class SaveGroupOverrideRequest
{
    private Long groupId;

    /** disabled / explicit_only */
    private String overrideMode;

    private String remark;
}
