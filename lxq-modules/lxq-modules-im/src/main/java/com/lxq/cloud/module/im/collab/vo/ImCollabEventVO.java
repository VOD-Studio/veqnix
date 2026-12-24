package com.lxq.cloud.module.im.collab.vo;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Data;

/**
 * 群协作事件 WS 帧载荷（collab_event）：任务确认/提醒、投票进度/截止的实时同步。
 *
 * <p>event 取值：task_created / task_confirmed / task_remind / task_finished /
 * task_item_changed / vote_created / vote_updated / vote_closed。</p>
 *
 * @author lxq
 */
@Data
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ImCollabEventVO
{
    /** 创建任务卡片消息 */
    public static final String EVENT_TASK_CREATED = "task_created";

    /** 有人确认任务（data 带 confirmedCount/pendingCount/userId） */
    public static final String EVENT_TASK_CONFIRMED = "task_confirmed";

    /** 任务提醒到点推送 */
    public static final String EVENT_TASK_REMIND = "task_remind";

    /** 任务完结/取消（data 带 status） */
    public static final String EVENT_TASK_FINISHED = "task_finished";

    /** 清单项勾选或取消（data 带该项最新内容和 itemDoneCount/itemTotal） */
    public static final String EVENT_TASK_ITEM_CHANGED = "task_item_changed";

    /** 创建投票卡片消息 */
    public static final String EVENT_VOTE_CREATED = "vote_created";

    /** 投票进度更新（data 带 tallies） */
    public static final String EVENT_VOTE_UPDATED = "vote_updated";

    /** 投票截止（手动或到点） */
    public static final String EVENT_VOTE_CLOSED = "vote_closed";

    private Long groupId;

    private String event;

    private Long taskId;

    private Long voteId;

    private Long actorUserId;

    /** 扩展载荷：确认统计/投票统计等（结构随 event 而定） */
    private Object data;
}
