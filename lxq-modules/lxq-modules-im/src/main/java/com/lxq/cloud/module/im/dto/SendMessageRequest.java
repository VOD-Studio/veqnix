package com.lxq.cloud.module.im.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 发送单聊消息请求。
 *
 * @author lxq
 */
@Data
public class SendMessageRequest
{
    @NotNull(message = "接收者ID不能为空")
    @Positive(message = "接收者ID不合法")
    private Long receiverId;

    @NotBlank(message = "消息内容不能为空")
    @Size(max = 2000, message = "消息内容不能超过2000个字符")
    private String content;

    /** 1文字（默认）2图片 3语音 5引用回复 6视频 9文件，文件只传附件 ID。 */
    private Integer msgType = 1;

    @NotBlank(message = "客户端消息ID不能为空")
    @Size(max = 64, message = "客户端消息ID不能超过64个字符")
    @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]{7,63}$", message = "客户端消息ID格式不正确")
    private String clientMsgId;
}
