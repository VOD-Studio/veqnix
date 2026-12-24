package com.lxq.cloud.module.im.event;

import com.lxq.cloud.module.im.vo.ImConversationPinVO;

/** 置顶是账号级偏好，仅同步给操作用户的在线设备。 */
public record ImConversationPinChangedEvent(Long userId, ImConversationPinVO pin)
{
}
