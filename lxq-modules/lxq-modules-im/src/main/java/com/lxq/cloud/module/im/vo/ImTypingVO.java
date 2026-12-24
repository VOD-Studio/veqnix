package com.lxq.cloud.module.im.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 「对方正在输入」事件（不落库，仅 WS 实时投递；前端在聊天窗标题栏显示数秒后自动消失）。
 *
 * @author lxq
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ImTypingVO
{
    /** 单聊会话ID（接收方以此匹配当前打开的聊天窗） */
    private Long conversationId;

    /** 输入方用户ID */
    private Long senderId;
}
