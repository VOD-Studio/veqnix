package com.lxq.cloud.module.im.collab.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 群任务确认名单项（已确认/未确认名单共用，confirmed 区分）。
 *
 * @author lxq
 */
@Data
public class ImTaskConfirmVO
{
    private Long userId;

    /** 是否已确认（0待确认 1已确认） */
    private Boolean confirmed;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss.SSS")
    private LocalDateTime confirmTime;

    /** 展示名（优先群昵称，回退平台昵称/账号） */
    private String displayName;

    private String avatar;
}
