package com.lxq.cloud.module.im.event;

import com.lxq.cloud.module.im.vo.ImVisibilityVO;

/** 仅同步给变更本人已连接的设备。 */
public record ImVisibilityChangedEvent(Long userId, ImVisibilityVO visibility)
{
}
