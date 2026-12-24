package com.lxq.cloud.module.im.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 头衔目录与公开展示共用的数据。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ImTitleVO
{
    private String titleCode;

    private String titleName;

    private String colorKey;

    private String iconKey;

    private String description;

    private int sortNo;

    private int status;
}
