package com.lxq.cloud.module.im.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 管理端用户审计卡片：用户信息 + IM 活跃统计。
 *
 * @author lxq
 */
@Data
public class ImMonitorUserVO
{
    private Long userId;

    private String userName;

    private String nickName;

    private String avatar;

    /** 是否在线（Redis im:online:{userId} 实时状态） */
    private boolean online;

    /** 参与的一对一会话数（不含已删除） */
    private Long conversationCount;

    /** 累计发送消息数（不含已删除） */
    private Long messageCount;

    /** 最近一次收发消息时间 */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss.SSS")
    private LocalDateTime lastActiveTime;
}
