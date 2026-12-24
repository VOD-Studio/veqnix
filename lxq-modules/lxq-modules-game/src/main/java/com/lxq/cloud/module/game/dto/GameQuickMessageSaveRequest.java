package com.lxq.cloud.module.game.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** 后台新增、修改游戏快捷消息请求。 */
@Data
public class GameQuickMessageSaveRequest
{
    @NotBlank(message = "请选择所属游戏")
    @Pattern(regexp = "^(ddz|nms|mahjong)$", message = "仅支持斗地主、牛马杀或红中麻将")
    private String gameType;

    @NotBlank(message = "快捷消息不能为空")
    @Size(max = 200, message = "快捷消息不能超过 200 个字符")
    private String content;

    @Min(value = 0, message = "排序值不能小于 0")
    @Max(value = 9999, message = "排序值不能大于 9999")
    private Integer sort;

    @Min(value = 0, message = "启用状态不合法")
    @Max(value = 1, message = "启用状态不合法")
    private Integer enabled;
}
