package com.lxq.cloud.module.im.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 好友备注修改请求。
 *
 * <p>空字符串表示恢复为好友当前昵称；备注只对设置者本人可见。
 *
 * @author lxq
 */
@Data
public class ImFriendRemarkRequest
{
    @NotNull(message = "请提供好友备注")
    @Size(max = 50, message = "好友备注不能超过50个字符")
    private String remark;
}
