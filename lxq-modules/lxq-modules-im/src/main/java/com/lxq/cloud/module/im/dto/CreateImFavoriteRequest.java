package com.lxq.cloud.module.im.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Data;

/** 只接收原消息定位信息，快照字段由服务端生成。 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class CreateImFavoriteRequest
{
    private Integer sourceType;
    private Long conversationId;
    private Long groupId;
    private Long messageId;
}
