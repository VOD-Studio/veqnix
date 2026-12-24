package com.lxq.cloud.module.game.vo;

import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 牛马杀动作审计视图（回放时间线）。
 *
 * @author lxq
 */
@Data
public class NmsMoveVO implements Serializable
{
    private static final long serialVersionUID = 1L;

    private Long id;

    private Long roomId;

    private Integer roundNo;

    private Integer moveNo;

    private Integer seatNo;

    private Long userId;

    private String nickName;

    private String action;

    private String detailJson;

    private Integer autoFlag;

    private LocalDateTime createTime;
}
