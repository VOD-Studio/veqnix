package com.lxq.cloud.module.im.notify.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 站内通知实体（用户数据被他人修改的定向提醒）。
 *
 * @author lxq
 */
@Data
@TableName("im_notify")
public class ImNotify implements Serializable
{
    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    private String domain;

    private String title;

    private String content;

    /** 字段级变更明细 JSON 数组 [{label,oldValue,newValue}]，可空 */
    private String detailJson;

    private Long relatedId;

    private Long actorUserId;

    private Boolean readFlag;

    private LocalDateTime createTime;
}
