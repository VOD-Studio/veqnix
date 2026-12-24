package com.lxq.cloud.module.im.collab.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 群投票视图对象：统计结果页与聊天卡片接口共用。
 *
 * @author lxq
 */
@Data
public class ImGroupVoteVO
{
    private Long voteId;

    private boolean federated;

    private Long groupId;

    private Long creatorId;

    /** 发起人展示名（群昵称优先） */
    private String creatorName;

    private String title;

    /** 投票模式（1单选 2多选） */
    private Integer mode;

    /** 投票状态（0投票中 1已截止） */
    private Integer status;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss.SSS")
    private LocalDateTime endTime;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss.SSS")
    private LocalDateTime createTime;

    /** 去重投票人数 */
    private int totalVoters;

    /** 当前查看者投过的选项ID（空=未投） */
    private List<Long> myOptionIds = new ArrayList<>();

    /** 选项与票数统计 */
    private List<ImVoteOptionVO> options = new ArrayList<>();
}
