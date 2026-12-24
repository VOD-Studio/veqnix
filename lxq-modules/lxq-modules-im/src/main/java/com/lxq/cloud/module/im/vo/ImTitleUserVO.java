package com.lxq.cloud.module.im.vo;

import lombok.Data;

/** 后台选择头衔授予对象时展示的账号摘要。 */
@Data
public class ImTitleUserVO
{
    private Long userId;

    private String userName;

    private String nickName;

    private String avatar;
}
