package com.lxq.cloud.module.game.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/**
 * 按房间号加入狼人杀房间请求。
 *
 * @author lxq
 */
@Data
public class WerewolfJoinByNoRequest
{
    @NotBlank(message = "房间号不能为空")
    private String roomNo;
}
