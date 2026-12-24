package com.lxq.cloud.module.im.collab.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 群任务视图对象：详情页与聊天卡片接口共用。
 *
 * @author lxq
 */
@Data
public class ImGroupTaskVO
{
    private Long taskId;

    private Long groupId;

    private Long creatorId;

    /** 创建者展示名（群昵称优先） */
    private String creatorName;

    private String title;

    private String description;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss.SSS")
    private LocalDateTime remindTime;

    /** 提醒是否已发送 */
    private Boolean remindSent;

    /** 任务状态（0进行中 1已完结 2已取消） */
    private Integer status;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss.SSS")
    private LocalDateTime createTime;

    /** 需确认总人数（建任务时的在群成员快照） */
    private int total;

    /** 已确认人数 */
    private int confirmedCount;

    /** 未确认人数（total - confirmedCount，卡片直接展示） */
    private int pendingCount;

    /** 当前查看者是否已确认（非名单成员为 null） */
    private Boolean myConfirmed;

    /** 清单，没有清单的任务为空数组 */
    private List<ImGroupTaskItemVO> items = new ArrayList<>();

    /** 清单已完成条数 */
    private int itemDoneCount;

    /** 确认名单（已确认排前由 SQL 决定） */
    private List<ImTaskConfirmVO> confirms = new ArrayList<>();
}
