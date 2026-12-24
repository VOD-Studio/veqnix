package com.lxq.cloud.module.im.dto;

import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 本人资料卡修改请求（目前仅签名与拍一拍用语，23 号脚本）。
 *
 * @author lxq
 */
@Data
public class ImProfileUpdateRequest
{
    /** IM 个人签名（null=不修改） */
    @Size(max = 200, message = "个人签名不能超过200个字符")
    private String signature;

    /** 拍一拍用语后缀（null=不修改；如"的肩膀"，空串=恢复默认话术） */
    @Size(max = 50, message = "拍一拍用语不能超过50个字符")
    private String patSuffix;
}
