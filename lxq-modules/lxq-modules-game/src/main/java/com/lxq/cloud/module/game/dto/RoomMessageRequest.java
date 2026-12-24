package com.lxq.cloud.module.game.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 对局内发送消息请求（纯文本，1~500 字符）。
 *
 * @author lxq
 */
@Data
public class RoomMessageRequest
{
    @NotBlank(message = "消息内容不能为空")
    @Size(max = 500, message = "消息内容不能超过500个字符")
    private String content;
}
