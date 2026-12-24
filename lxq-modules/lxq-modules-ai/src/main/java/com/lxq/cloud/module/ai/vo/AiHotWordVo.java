package com.lxq.cloud.module.ai.vo;

import lombok.Data;

/**
 * 热词 VO
 *
 * @author lxq
 */
@Data
public class AiHotWordVo
{
    private String word;

    /** 权重（命中次数，词云大小依据） */
    private Long weight;
}
