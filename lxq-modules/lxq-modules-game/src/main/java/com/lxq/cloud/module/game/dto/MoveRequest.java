package com.lxq.cloud.module.game.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * 落子请求（REST 通道；WS 通道用 WsMoveRequest）。坐标精确范围由各游戏规则校验。
 *
 * @author lxq
 */
@Data
public class MoveRequest
{
    @NotNull(message = "横坐标不能为空")
    @Min(value = 0, message = "横坐标不能为负")
    @Max(value = 99, message = "横坐标超出范围")
    private Integer x;

    @NotNull(message = "纵坐标不能为空")
    @Min(value = 0, message = "纵坐标不能为负")
    @Max(value = 99, message = "纵坐标超出范围")
    private Integer y;
}
