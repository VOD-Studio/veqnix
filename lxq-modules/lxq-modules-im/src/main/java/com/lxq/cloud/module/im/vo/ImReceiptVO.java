package com.lxq.cloud.module.im.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 消息送达或已读回执。
 *
 * @author lxq
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ImReceiptVO
{
    private Long conversationId;

    /** 状态变更覆盖到的最大消息ID。 */
    private Long messageId;

    /** 1已送达，2已读。 */
    private Integer status;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss.SSS")
    private LocalDateTime time;
}
