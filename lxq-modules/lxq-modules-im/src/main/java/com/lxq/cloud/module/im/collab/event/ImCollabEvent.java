package com.lxq.cloud.module.im.collab.event;

import com.lxq.cloud.module.im.collab.vo.ImCollabEventVO;

import java.util.List;

/**
 * 群协作事件（collab_event 推送统一入口）。
 *
 * @param payload 事件载荷（event/群ID/任务或投票ID/统计载荷）
 * @param targetUserIds 推送目标快照（事务内确定；AFTER_COMMIT 阶段按目标逐个投递）
 *
 * @author lxq
 */
public record ImCollabEvent(ImCollabEventVO payload, List<Long> targetUserIds)
{
}
