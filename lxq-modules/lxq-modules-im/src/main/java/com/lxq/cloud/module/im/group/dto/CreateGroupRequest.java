package com.lxq.cloud.module.im.group.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

/**
 * 创建群聊请求。
 *
 * @author lxq
 */
@Data
public class CreateGroupRequest
{
    @NotBlank(message = "群名称不能为空")
    @Size(max = 30, message = "群名称不能超过30个字符")
    private String name;

    /** 初始成员（不含创建者本人，至少 1 人，单次最多 199 人） */
    @NotEmpty(message = "请至少选择1名初始成员")
    @Size(max = 199, message = "初始成员不能超过199人")
    private List<Long> memberIds;

    /** 群头像相对路径（可空，前端首字彩色兜底） */
    @Size(max = 190, message = "群头像路径过长")
    private String avatar;
}
