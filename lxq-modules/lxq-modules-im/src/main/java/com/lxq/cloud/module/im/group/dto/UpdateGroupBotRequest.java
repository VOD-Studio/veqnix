package com.lxq.cloud.module.im.group.dto;

import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 修改群机器人配置请求（仅群主和管理员可调用）。
 */
@Data
public class UpdateGroupBotRequest
{
    private Boolean enabled;

    @Size(max = 30, message = "机器人昵称不能超过30个字符")
    private String botName;

    @Size(max = 190, message = "机器人头像路径过长")
    private String botAvatar;
}
