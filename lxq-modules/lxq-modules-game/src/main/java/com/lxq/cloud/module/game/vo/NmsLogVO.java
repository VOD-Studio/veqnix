package com.lxq.cloud.module.game.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * 牛马杀公开日志行（nms.state.logs / 终局战报复用）。
 *
 * @author lxq
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class NmsLogVO implements Serializable
{
    private static final long serialVersionUID = 1L;

    private Long no;

    private String text;

    /** action/damage/heal/money/death/system（前端配色） */
    private String tag;
}
