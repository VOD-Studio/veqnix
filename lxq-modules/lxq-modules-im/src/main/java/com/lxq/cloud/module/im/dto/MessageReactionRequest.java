package com.lxq.cloud.module.im.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/** 添加或取消一条消息上的表情回应。 */
@Data
public class MessageReactionRequest
{
    /** 表情字符，如 👍 */
    @NotBlank(message = "请选择回应的表情")
    private String emoji;

    /** true 添加，false 取消；重复提交结果不变 */
    @NotNull(message = "请选择添加或取消回应")
    private Boolean active;
}
