package com.lxq.cloud.module.game.vo;

import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 麻将动作审计条目（门户时间线进行中脱敏 / 后台全量）。
 *
 * @author lxq
 */
@Data
public class MahjongMoveVO implements Serializable
{
    private static final long serialVersionUID = 1L;

    private Long id;

    private Long roomId;

    private Integer turnNo;

    private Integer moveNo;

    private Integer seatNo;

    private Long userId;

    private String nickName;

    private String action;

    private String actionLabel;

    private String detailJson;

    private Integer autoFlag;

    private LocalDateTime createTime;
}
