package com.lxq.cloud.module.game.vo;

import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 狼人杀审计时间线条目（detailJson 可能已按查看者身份脱敏——机密动作对无权者置 {"redacted":true}）。
 *
 * @author lxq
 */
@Data
public class WerewolfMoveVO implements Serializable
{
    private static final long serialVersionUID = 1L;

    private Long id;

    private Long roomId;

    private Integer dayNo;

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
