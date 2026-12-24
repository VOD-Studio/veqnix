package com.lxq.cloud.module.game.vo;

import lombok.Data;

import java.io.Serializable;
import java.util.List;

/**
 * 牛马杀后台对局记录明细（终局全量：全员身份 + 完整审计时间线）。
 *
 * @author lxq
 */
@Data
public class NmsAdminRecordDetailVO implements Serializable
{
    private static final long serialVersionUID = 1L;

    private NmsAdminRecordVO record;

    /** 全员信息（身份全亮——后台审计视角） */
    private List<NmsSeatVO> seats;

    /** 审计时间线 */
    private List<NmsMoveVO> moves;
}
