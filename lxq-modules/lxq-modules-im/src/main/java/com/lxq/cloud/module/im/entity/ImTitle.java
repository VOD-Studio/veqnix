package com.lxq.cloud.module.im.entity;

import lombok.AllArgsConstructor;
import lombok.Getter;

/** 管理端可维护的头衔目录字段。 */
@Getter
@AllArgsConstructor
public class ImTitle
{
    private final String titleCode;

    private final String titleName;

    private final String colorKey;

    private final String iconKey;

    private final String description;

    private final int sortNo;

    private final int status;
}
