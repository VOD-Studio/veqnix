package com.lxq.cloud.module.im.group.dto;

import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 群主或管理员的群信息修改请求，至少提供群名或群头像中的一项。
 *
 * @author lxq
 */
@Data
public class UpdateGroupRequest
{
    @Size(max = 30, message = "群名称不能超过30个字符")
    private String name;

    /** 群头像相对路径；空串=恢复默认（首字彩色头像） */
    @Size(max = 190, message = "群头像路径过长")
    private String avatar;
}
