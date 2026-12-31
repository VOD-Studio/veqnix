package com.lxq.cloud.module.im.vo;

import lombok.Data;

/**
 * 聊天用户公开摘要。
 *
 * @author lxq
 */
@Data
public class ImUserVO
{
    private Long userId;

    private String userName;

    private String nickName;

    /** 当前登录用户为该联系人设置的展示备注；未设置时回退好友昵称。 */
    private String remark;

    private String avatar;

    private boolean online;

    private boolean away;

    private boolean bot;

    private Boolean qqBound = false;
}
