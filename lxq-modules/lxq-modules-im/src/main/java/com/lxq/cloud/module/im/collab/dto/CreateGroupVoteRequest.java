package com.lxq.cloud.module.im.collab.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 创建群投票请求：选项 2~10 个，截止时间可空（手动截止）。
 *
 * @author lxq
 */
@Data
public class CreateGroupVoteRequest
{
    /** 投票标题（1~60字符） */
    @NotBlank(message = "投票标题不能为空")
    @Size(max = 60, message = "投票标题不能超过60个字符")
    private String title;

    /** 投票模式（1单选 2多选） */
    @NotNull(message = "请选择投票模式")
    private Integer mode;

    /** 选项内容（2~10 个，每个 1~60 字符） */
    @NotEmpty(message = "请至少填写2个选项")
    private List<@NotBlank(message = "选项内容不能为空") @Size(max = 60, message = "选项不能超过60个字符") String> options;

    /** 截止时间（可空为手动截止；须晚于当前时间） */
    private LocalDateTime endTime;

    /** 仅归属站可主动把群投票同步到跨站会话，缺省为站内投票。 */
    private boolean federated;
}
