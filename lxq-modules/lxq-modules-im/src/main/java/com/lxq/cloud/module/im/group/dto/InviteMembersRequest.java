package com.lxq.cloud.module.im.group.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

/**
 * 邀请成员入群请求。
 *
 * @author lxq
 */
@Data
public class InviteMembersRequest
{
    /** 被邀请用户ID列表（单次最多 50 人） */
    @NotEmpty(message = "请选择要邀请的成员")
    @Size(max = 50, message = "单次邀请不能超过50人")
    private List<Long> memberIds;
}
