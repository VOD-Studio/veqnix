package com.lxq.cloud.module.ai.vo;

import lombok.Data;

/**
 * 趋势点 VO（day/count 与前端看板契约一致；调用趋势 count=次数，Token 趋势 count=token 数）
 *
 * @author lxq
 */
@Data
public class AiTrendVo
{
    /** 日期 yyyy-MM-dd */
    private String day;

    /** 数量（调用趋势为次数，Token 趋势为 token 数） */
    private Long count;
}
