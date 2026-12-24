package com.lxq.cloud.module.im.entity;

import com.lxq.cloud.module.im.vo.ImTitleVO;
import lombok.Data;

import java.time.LocalDateTime;

/** 授予记录及其关联的头衔目录数据。 */
@Data
public class ImUserTitle
{
    private Long userId;

    private Long awardedBy;

    private LocalDateTime awardedAt;

    private String titleCode;

    private String titleName;

    private String colorKey;

    private String iconKey;

    private String description;

    private int sortNo;

    private int status;

    public ImTitleVO toVO()
    {
        return new ImTitleVO(titleCode, titleName, colorKey, iconKey, description, sortNo, status);
    }
}
