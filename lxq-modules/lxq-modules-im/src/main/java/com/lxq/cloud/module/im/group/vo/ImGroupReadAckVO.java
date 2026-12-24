package com.lxq.cloud.module.im.group.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.AllArgsConstructor;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 群已读回执（仅回执本人，不广播其他成员）。
 *
 * @author lxq
 */
@Data
@AllArgsConstructor
public class ImGroupReadAckVO
{
    private Long groupId;

    private Long lastReadMessageId;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss.SSS")
    private LocalDateTime time;
}
