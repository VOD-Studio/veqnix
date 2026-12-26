package com.lxq.cloud.module.im.group.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** 群聊游戏邀请卡片请求。卡片内容由服务端校验为有效的开放房间载荷。 */
@Data
public class SendGameInviteRequest
{
    @NotBlank(message = "邀请内容不能为空")
    @Size(max = 2000, message = "邀请内容过长")
    private String content;

    @NotBlank(message = "客户端消息ID不能为空")
    @Size(max = 64, message = "客户端消息ID不能超过64个字符")
    @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]{7,63}$", message = "客户端消息ID格式不正确")
    private String clientMsgId;
}
