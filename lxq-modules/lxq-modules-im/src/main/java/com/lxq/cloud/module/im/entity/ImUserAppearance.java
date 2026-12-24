package com.lxq.cloud.module.im.entity;

import lombok.Data;

/** 用户的个人聊天外观，头衔编码按佩戴顺序存为 JSON。 */
@Data
public class ImUserAppearance
{
    private Long userId;
    private String avatarFrameId;
    private String bubbleThemeId;
    private String titleCodes;
    private long revision;
}
