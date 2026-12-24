package com.lxq.cloud.module.im.group.vo;

import lombok.Data;

/** 群消息已读成员的展示资料。 */
@Data
public class ImGroupReaderVO
{
    private Long userId;
    private String displayName;
    private String avatar;
}
