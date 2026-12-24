package com.lxq.cloud.module.im.dto;

import lombok.Data;

/**
 * 「对方正在输入」上行帧载荷（仅单聊）。
 *
 * <p>瞬态提示不落库：参数不合法/两人无会话时服务端静默忽略（不回 error 帧，
 * 避免 error 帧误伤前端待确认消息的失败标记），故不加校验注解、由处理器手判。</p>
 *
 * @author lxq
 */
@Data
public class TypingRequest
{
    /** 接收方用户ID（单聊对方） */
    private Long receiverId;
}
