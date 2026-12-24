package com.lxq.cloud.module.im.group.event;

import com.lxq.cloud.module.im.group.vo.ImGroupEventVO;

import java.util.List;

/**
 * 群变更事件（group_event 推送统一入口）。
 *
 * @param payload 变更载荷（action/操作人/涉及成员/群信息）
 * @param targetUserIds 推送目标快照（事务内确定；解散场景必须含解散前全体成员，
 *                      被踢场景必须含被踢者本人——AFTER_COMMIT 阶段成员状态已变更，现查查不到）
 */
public record ImGroupActionEvent(ImGroupEventVO payload, List<Long> targetUserIds)
{
}
