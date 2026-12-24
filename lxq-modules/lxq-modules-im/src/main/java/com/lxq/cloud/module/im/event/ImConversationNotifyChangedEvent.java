package com.lxq.cloud.module.im.event;

import com.lxq.cloud.module.im.vo.ImConversationNotifyVO;

/** 免打扰是账号级偏好，仅同步给操作用户的在线设备，并唤醒系统通知重新核对未读。 */
public record ImConversationNotifyChangedEvent(Long userId, ImConversationNotifyVO state)
{
}
