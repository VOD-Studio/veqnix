package com.lxq.cloud.module.im.collab.dto;

import jakarta.validation.constraints.NotEmpty;
import lombok.Data;

import java.util.List;

/**
 * 投票请求：携带所选选项ID列表（改票为整删重投，重复提交同票幂等）。
 *
 * @author lxq
 */
@Data
public class CastVoteRequest
{
    /** 所选选项ID（单选 1 个；多选 1~选项总数） */
    @NotEmpty(message = "请选择投票选项")
    private List<Long> optionIds;
}
