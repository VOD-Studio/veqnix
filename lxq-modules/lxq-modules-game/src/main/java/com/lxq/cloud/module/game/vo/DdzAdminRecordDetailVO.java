package com.lxq.cloud.module.game.vo;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serializable;
import java.util.List;

/**
 * 后台斗地主对局详情（完整动作时间线 + 原始发牌 JSON；审计无脱敏）。
 *
 * @author lxq
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class DdzAdminRecordDetailVO extends DdzAdminRecordVO implements Serializable
{
    private static final long serialVersionUID = 1L;

    /** 完整动作序列（回放时间线；DEAL 含全员手牌） */
    private List<DdzMoveVO> moves;

    /** 最近一次发牌的原始 JSON（"查看原始数据"用） */
    private String dealJson;

    /** 地主座位 */
    private Integer landlordSeat;

    /** 地主叫分 */
    private Integer bidScore;
}
