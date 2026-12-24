package com.lxq.cloud.module.im.notify.vo;

import lombok.Data;

/**
 * 站内通知单字段变更明细（label 中文名 + 旧值→新值展示文本）。
 *
 * @author lxq
 */
@Data
public class ImNotifyChangeVO
{
    private String label;

    private String oldValue;

    private String newValue;
}
