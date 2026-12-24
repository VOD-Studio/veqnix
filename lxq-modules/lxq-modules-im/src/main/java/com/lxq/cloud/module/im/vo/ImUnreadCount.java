package com.lxq.cloud.module.im.vo;

import lombok.Data;

/** 未读总数所需的行数据，已停用或删除的单聊对端只计入总数。 */
@Data
public class ImUnreadCount
{
    private Long id;
    private int unreadCount;
    private boolean visible;
}
