package com.lxq.cloud.module.game.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Data;

/**
 * 邀请对战请求（受邀人来自全平台用户搜索，与 IM 拉群选人同源）。
 *
 * @author lxq
 */
@Data
public class InviteRequest
{
    @NotNull(message = "受邀用户不能为空")
    @Positive(message = "受邀用户不合法")
    private Long inviteeId;
}
