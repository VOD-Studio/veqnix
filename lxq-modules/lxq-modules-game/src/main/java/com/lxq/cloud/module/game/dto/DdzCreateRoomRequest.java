package com.lxq.cloud.module.game.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * 创建斗地主房间请求。
 *
 * @author lxq
 */
@Data
public class DdzCreateRoomRequest
{
    /** 人数模式（3=三人一副牌 4=四人两副牌） */
    @NotNull(message = "人数模式不能为空")
    @Min(value = 3, message = "人数模式只支持 3 人或 4 人")
    @Max(value = 4, message = "人数模式只支持 3 人或 4 人")
    private Integer playerMode;

    /** 谁能加入（PUBLIC 所有人 / FRIEND 房主的好友 / CODE 凭房间号，默认 PUBLIC） */
    private String accessMode;

    /** 打几局（4/8/16），不传只打一局 */
    private Integer rounds;
}
