package com.lxq.cloud.module.game.vo;

import lombok.Data;

import java.io.Serializable;
import java.util.List;

/**
 * 出牌提示结果（mustPass=true 表示要不起，前端直接勾"不出"）。
 *
 * @author lxq
 */
@Data
public class DdzHintVO implements Serializable
{
    private static final long serialVersionUID = 1L;

    private Boolean mustPass;

    /** 建议出的牌（服务端引擎按最小压制给出） */
    private List<Integer> cards;
}
