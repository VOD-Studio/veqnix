package com.lxq.cloud.module.im.collab.vo;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 投票选项统计项：票数 + 投票人名单（统计页直接渲染）。
 *
 * @author lxq
 */
@Data
public class ImVoteOptionVO
{
    private Long optionId;

    private String content;

    private Integer sortNo;

    /** 该选项票数 */
    private int ballotCount;

    /** 投给该选项的成员名单（detail 查询填充；轻量事件推送时可为空） */
    private List<ImVoterVO> voters = new ArrayList<>();
}
