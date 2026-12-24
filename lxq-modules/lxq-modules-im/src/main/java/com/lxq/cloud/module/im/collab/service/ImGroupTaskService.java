package com.lxq.cloud.module.im.collab.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.im.collab.dto.CreateGroupTaskRequest;
import com.lxq.cloud.module.im.collab.dto.GroupTaskItemRequest;
import com.lxq.cloud.module.im.collab.entity.ImGroupTask;
import com.lxq.cloud.module.im.collab.entity.ImGroupTaskConfirm;
import com.lxq.cloud.module.im.collab.entity.ImGroupTaskItem;
import com.lxq.cloud.module.im.collab.event.ImCollabEvent;
import com.lxq.cloud.module.im.collab.mapper.ImGroupTaskConfirmMapper;
import com.lxq.cloud.module.im.collab.mapper.ImGroupTaskItemMapper;
import com.lxq.cloud.module.im.collab.mapper.ImGroupTaskMapper;
import com.lxq.cloud.module.im.collab.vo.ImCollabEventVO;
import com.lxq.cloud.module.im.collab.vo.ImGroupTaskItemVO;
import com.lxq.cloud.module.im.collab.vo.ImGroupTaskVO;
import com.lxq.cloud.module.im.collab.vo.ImTaskConfirmVO;
import com.lxq.cloud.module.im.group.entity.ImGroup;
import com.lxq.cloud.module.im.group.entity.ImGroupMessage;
import com.lxq.cloud.module.im.federation.ImFederationStore;
import com.lxq.cloud.module.im.group.entity.ImGroupMember;
import com.lxq.cloud.module.im.group.mapper.ImGroupMapper;
import com.lxq.cloud.module.im.group.mapper.ImGroupMemberMapper;
import com.lxq.cloud.module.im.group.service.ImGroupMessageService;
import com.lxq.cloud.module.im.group.service.ImGroupService;
import com.lxq.cloud.module.im.mapper.ImUserMapper;
import com.lxq.cloud.module.im.service.ImMessageContentValidator;
import com.lxq.cloud.module.im.vo.ImUserVO;
import com.lxq.common.core.exception.ServiceException;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * IM 群任务服务（创建/确认/详情/完结）：确认名单在建任务时按当期在群成员快照预插，
 * "谁已确认/谁没确认"按 confirmed 列直接查询；卡片经群系统消息（msgType=10）进聊天流。
 *
 * <p>提醒到点推送由 {@link ImGroupCollabScheduler} 轮询触发；
 * 实时事件经 ImCollabEvent（AFTER_COMMIT）→ Redis Pub/Sub 逐成员投递 collab_event 帧。</p>
 *
 * @author lxq
 */
@Service
@RequiredArgsConstructor
public class ImGroupTaskService
{
    /** 卡片消息 content 构建用（{"type":"task","taskId":..,"title":..,"remindTime":..}） */
    private static final DateTimeFormatter REMIND_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    /** 单群进行中任务上限（防卡片刷屏） */
    private static final int MAX_ACTIVE_TASKS_PER_GROUP = 50;

    /** 单个任务的清单上限 */
    private static final int MAX_ITEMS_PER_TASK = 20;

    private final ImGroupTaskMapper taskMapper;
    private final ImGroupTaskConfirmMapper confirmMapper;
    private final ImGroupTaskItemMapper itemMapper;
    private final ImGroupMapper groupMapper;
    private final ImGroupMemberMapper memberMapper;
    private final ImUserMapper userMapper;
    private final ImGroupService groupService;
    private final ImGroupMessageService groupMessageService;
    private final ApplicationEventPublisher eventPublisher;
    private final ObjectMapper objectMapper;
    private final ImFederationStore federation;

    /**
     * 创建群任务：任务 + 全员确认名单 + 聊天流卡片消息，一并落库后全员推 task_created。
     */
    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public ImGroupTaskVO create(Long userId, Long groupId, CreateGroupTaskRequest request)
    {
        groupMapper.lockGroup(groupId);
        ImGroupMember actor = groupService.requireActiveMember(groupId, userId);
        var room = groupService.requireLocalGroupManagement(groupId);
        boolean shared = request.isFederated();
        if (shared && (room == null || room.archived() || !room.isOwner() || Boolean.TRUE.equals(actor.getMuted())))
            throw new ServiceException("仅归属站未被禁言的群成员可发布跨站任务");
        List<GroupTaskItemRequest> items = request.getItems() == null ? List.of() : request.getItems();
        if (shared && !items.isEmpty())
            throw new ServiceException("跨站任务暂不支持清单");
        ImGroup group = requireActiveGroup(groupId);
        if (taskMapper.countActiveTasks(groupId) >= MAX_ACTIVE_TASKS_PER_GROUP)
        {
            throw new ServiceException("本群进行中的任务已达上限（" + MAX_ACTIVE_TASKS_PER_GROUP + "个）");
        }
        String title = normalizeTitle(request.getTitle());
        String description = request.getDescription() == null ? "" : request.getDescription().strip();
        if (description.length() > 500)
        {
            throw new ServiceException("任务说明不能超过500个字符");
        }
        LocalDateTime remindTime = normalizeRemindTime(request.getRemindTime());

        List<Long> memberIds = shared ? memberMapper.selectActiveMemberIds(groupId) : localMembers(groupId);
        ImGroupTask task = insertTask(userId, groupId, title, description, remindTime, memberIds);
        insertItems(task.getId(), items, memberIds);
        String content = buildCardContent(task);
        if (shared)
            groupMessageService.sendFederatedTaskCard(task, content, memberIds);
        else
            groupMessageService.sendCollaborationCard(userId, groupId, ImMessageContentValidator.TASK_MESSAGE_TYPE,
                    content, "task-card-" + task.getId());
        publishTaskEvent(ImCollabEventVO.EVENT_TASK_CREATED, group, task, userId, memberIds.size(), 0);
        return buildDetail(task, userId, confirmMapper.selectTaskConfirms(task.getId()));
    }

    /** 由已校验来源的归属站创建事件调用。提醒在接收站按同一时刻本地执行。 */
    public String importCard(ImGroupMessage message, String title,
                             String description, LocalDateTime reminder, List<Long> roster)
    {
        ImGroupTask task = insertTask(message.getSenderId(), message.getGroupId(), normalizeTitle(title),
                description, reminder, roster);
        message.setClientMsgId("task-card-" + task.getId());
        return buildCardContent(task);
    }

    private ImGroupTask insertTask(long userId, long groupId, String title, String description,
                                   LocalDateTime remindTime, List<Long> memberIds)
    {
        LocalDateTime now = LocalDateTime.now();
        ImGroupTask task = new ImGroupTask();
        task.setGroupId(groupId);
        task.setCreatorId(userId);
        task.setTitle(title);
        task.setDescription(description);
        task.setRemindTime(remindTime);
        task.setRemindSent(false);
        task.setStatus(ImGroupTask.STATUS_ACTIVE);
        task.setDelFlag("0");
        task.setCreateTime(now);
        task.setUpdateTime(now);
        taskMapper.insert(task);

        for (Long memberId : memberIds)
        {
            ImGroupTaskConfirm confirm = new ImGroupTaskConfirm();
            confirm.setTaskId(task.getId());
            confirm.setUserId(memberId);
            confirm.setConfirmed(false);
            confirm.setCreateTime(now);
            confirm.setUpdateTime(now);
            confirmMapper.insert(confirm);
        }

        return task;
    }

    private void insertItems(Long taskId, List<GroupTaskItemRequest> items, List<Long> memberIds)
    {
        if (items.size() > MAX_ITEMS_PER_TASK)
        {
            throw new ServiceException("清单不能超过" + MAX_ITEMS_PER_TASK + "条");
        }
        int sortNo = 0;
        for (GroupTaskItemRequest request : items)
        {
            String content = request == null || request.getContent() == null ? "" : request.getContent().strip();
            if (content.isEmpty() || content.length() > 60 || content.indexOf('\0') >= 0)
            {
                throw new ServiceException("清单内容须为1~60个字符");
            }
            if (request.getAssigneeId() != null && !memberIds.contains(request.getAssigneeId()))
            {
                throw new ServiceException("清单负责人须为本站在群成员");
            }
            ImGroupTaskItem item = new ImGroupTaskItem();
            item.setTaskId(taskId);
            item.setSortNo(++sortNo);
            item.setContent(content);
            item.setAssigneeId(request.getAssigneeId());
            itemMapper.insert(item);
        }
    }

    /** 本群进行中且本人在名单内的任务。撤回或对本人不可见的跨站任务不返回。 */
    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class, readOnly = true)
    public List<ImGroupTaskVO> activeTasks(Long userId, Long groupId)
    {
        groupService.requireActiveMember(groupId, userId);
        return taskMapper.selectMyActiveTasks(groupId, userId).stream()
                .filter(task -> !federation.isEnabled()
                        || !taskMapper.invisibleSharedCard(groupId, task.getId(), userId))
                .map(task -> buildDetail(task, userId, confirmMapper.selectTaskConfirms(task.getId())))
                .toList();
    }

    /** 勾选或取消勾选清单项，重复操作保持原状。有负责人时仅负责人和创建者可操作，否则名单内成员都可以。 */
    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public ImGroupTaskVO updateItem(Long userId, Long groupId, Long taskId, Long itemId, boolean done)
    {
        groupMapper.lockGroup(groupId);
        groupService.requireActiveMember(groupId, userId);
        ImGroup group = requireActiveGroup(groupId);
        ImGroupTask task = requireActiveTask(groupId, taskId);
        checkSharedVisibility(task, userId);
        List<ImTaskConfirmVO> confirms = confirmMapper.selectTaskConfirms(taskId);
        if (confirms.stream().noneMatch(member -> Objects.equals(member.getUserId(), userId)))
        {
            throw new ServiceException("你不在该任务的名单中");
        }
        ImGroupTaskItem item = itemMapper.selectById(itemId);
        if (item == null || !Objects.equals(item.getTaskId(), taskId))
        {
            throw new ServiceException("清单项不存在");
        }
        if (item.getAssigneeId() != null && !Objects.equals(item.getAssigneeId(), userId)
                && !Objects.equals(task.getCreatorId(), userId))
        {
            throw new ServiceException("这一项由其他人负责");
        }
        boolean changed = done != (item.getDoneBy() != null);
        if (changed)
        {
            itemMapper.updateDone(itemId, done ? userId : null);
        }
        ImGroupTaskVO view = buildDetail(task, userId, confirms);
        if (changed)
        {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("item", view.getItems().stream()
                    .filter(value -> Objects.equals(value.getItemId(), itemId)).findFirst().orElseThrow());
            data.put("itemDoneCount", view.getItemDoneCount());
            data.put("itemTotal", view.getItems().size());
            publishTaskEvent(ImCollabEventVO.EVENT_TASK_ITEM_CHANGED, group, task, userId, data);
        }
        return view;
    }

    /** 确认任务：仅确认名单内成员；统计随事件实时同步全员。 */
    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public ImGroupTaskVO confirm(Long userId, Long groupId, Long taskId)
    {
        // 先锁群行，再读取状态与确认名单，避免在等待群锁时建立过期的事务快照。
        groupMapper.lockGroup(groupId);
        ImGroupTask task = requireActiveTask(groupId, taskId);
        checkSharedVisibility(task,userId);
        ImGroupMember actor = groupService.requireActiveMember(groupId, userId);
        var room = groupService.requireLocalGroupManagement(groupId);
        if (room != null && !room.archived() && !ImFederationStore.isShadowId(userId))
        {
            if (Boolean.TRUE.equals(actor.getMuted())) throw new ServiceException("已被禁言，不能发送跨站确认");
            federation.appendTaskChange(room, task, userId, "confirm", actor.getJoinMessageId());
        }
        ImGroup group = requireActiveGroup(groupId);

        ImGroupTaskConfirm mine = confirmMapper.selectOne(new LambdaQueryWrapper<ImGroupTaskConfirm>()
                .eq(ImGroupTaskConfirm::getTaskId, taskId)
                .eq(ImGroupTaskConfirm::getUserId, userId));
        if (mine == null)
        {
            throw new ServiceException("你不在该任务的确认名单中");
        }
        if (!Boolean.TRUE.equals(mine.getConfirmed()))
        {
            mine.setConfirmed(true);
            mine.setConfirmTime(LocalDateTime.now());
            mine.setUpdateTime(LocalDateTime.now());
            confirmMapper.updateById(mine);
        }
        else
        {
            throw new ServiceException("你已确认过该任务");
        }

        List<ImTaskConfirmVO> confirms = confirmMapper.selectTaskConfirms(taskId);
        int confirmedCount = (int) confirms.stream().filter(item -> Boolean.TRUE.equals(item.getConfirmed())).count();
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("userId", userId);
        data.put("displayName", resolveDisplayName(task.getGroupId(), userId));
        data.put("confirmedCount", confirmedCount);
        data.put("pendingCount", confirms.size() - confirmedCount);
        data.put("total", confirms.size());
        publishTaskEvent(ImCollabEventVO.EVENT_TASK_CONFIRMED, group, task, userId, data);

        return buildDetail(task, userId, confirms);
    }

    /** 任务详情：名单 + 统计 + 本人确认态。 */
    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class, readOnly = true)
    public ImGroupTaskVO detail(Long userId, Long groupId, Long taskId)
    {
        groupService.requireActiveMember(groupId, userId);
        ImGroupTask task = requireVisibleTask(groupId, taskId);
        checkSharedVisibility(task,userId);
        return buildDetail(task, userId, confirmMapper.selectTaskConfirms(taskId));
    }

    /** 完结/取消任务：仅创建者。status 随事件同步全员卡片。 */
    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public ImGroupTaskVO finish(Long userId, Long groupId, Long taskId, boolean cancel)
    {
        return finish(userId, groupId, taskId, cancel, false);
    }

    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public ImGroupTaskVO finish(Long userId, Long groupId, Long taskId, boolean cancel, boolean sharedBot)
    {
        groupMapper.lockGroup(groupId);
        groupService.requireActiveMember(groupId, userId);
        var room = groupService.requireLocalGroupManagement(groupId);
        if (sharedBot && (room == null || room.archived() || !room.isOwner()
                || taskMapper.sharedBotTasks(groupId,taskId).isEmpty()))
            throw new ServiceException("该任务不在当前共享范围内");
        ImGroupTask task = requireVisibleTask(groupId, taskId);
        checkSharedVisibility(task,userId);
        if (!Objects.equals(task.getCreatorId(), userId))
        {
            throw new ServiceException("仅任务创建者可以操作");
        }
        if (task.getStatus() != ImGroupTask.STATUS_ACTIVE)
        {
            throw new ServiceException("任务已结束");
        }
        ImGroup group = requireActiveGroup(groupId);
        if (room != null && !room.archived() && !ImFederationStore.isShadowId(userId))
            federation.appendTaskChange(room, task, userId, cancel ? "cancel" : "finish", 0L);
        int newStatus = cancel ? ImGroupTask.STATUS_CANCELLED : ImGroupTask.STATUS_FINISHED;
        ImGroupTask update = new ImGroupTask();
        update.setId(taskId);
        update.setStatus(newStatus);
        update.setUpdateTime(LocalDateTime.now());
        taskMapper.updateById(update);

        task.setStatus(newStatus);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("status", newStatus);
        publishTaskEvent(ImCollabEventVO.EVENT_TASK_FINISHED, group, task, userId, data);
        return buildDetail(task, userId, confirmMapper.selectTaskConfirms(taskId));
    }

    /** 提醒到点：置位后全员推 task_remind（scheduler 调用，事务内完成防重发标记）。 */
    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public boolean fireReminder(Long groupId, Long taskId)
    {
        groupMapper.lockGroup(groupId);
        ImGroupTask task = taskMapper.selectById(taskId);
        if (task == null || !Objects.equals(task.getGroupId(), groupId))
        {
            return false;
        }
        if (taskMapper.markRemindSent(taskId) != 1)
        {
            return false;
        }
        ImGroup group = groupMapper.selectById(groupId);
        if (group == null || !"0".equals(group.getDelFlag()) || !ImGroup.STATUS_NORMAL.equals(group.getStatus()))
        {
            return false;
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("title", task.getTitle());
        data.put("remindTime", task.getRemindTime() == null ? null
                : REMIND_FORMATTER.format(task.getRemindTime()));
        publishTaskEvent(ImCollabEventVO.EVENT_TASK_REMIND, group, task, task.getCreatorId(), data);
        return true;
    }

    // ------------------------------------------------------------------
    // 内部工具
    // ------------------------------------------------------------------

    private void checkSharedVisibility(ImGroupTask task, Long userId)
    {
        if (federation.isEnabled() && taskMapper.invisibleSharedCard(task.getGroupId(),task.getId(),userId))
            throw new ServiceException("群任务卡片已撤回或不可见");
    }

    private ImGroupTask requireVisibleTask(Long groupId, Long taskId)
    {
        if (taskId == null || taskId <= 0)
        {
            throw new ServiceException("任务ID不合法");
        }
        ImGroupTask task = taskMapper.selectById(taskId);
        if (task == null || !Objects.equals(task.getGroupId(), groupId) || !"0".equals(task.getDelFlag()))
        {
            throw new ServiceException("任务不存在");
        }
        return task;
    }

    private ImGroupTask requireActiveTask(Long groupId, Long taskId)
    {
        ImGroupTask task = requireVisibleTask(groupId, taskId);
        if (task.getStatus() != ImGroupTask.STATUS_ACTIVE)
        {
            throw new ServiceException("任务已结束");
        }
        return task;
    }

    private ImGroup requireActiveGroup(Long groupId)
    {
        ImGroup group = groupMapper.selectById(groupId);
        if (group == null || !"0".equals(group.getDelFlag()) || !ImGroup.STATUS_NORMAL.equals(group.getStatus()))
        {
            throw new ServiceException("群聊不存在或已解散");
        }
        return group;
    }

    private String normalizeTitle(String title)
    {
        if (title == null || title.strip().isEmpty())
        {
            throw new ServiceException("任务标题不能为空");
        }
        String value = title.strip();
        if (value.length() > 60)
        {
            throw new ServiceException("任务标题不能超过60个字符");
        }
        if (value.indexOf('\0') >= 0)
        {
            throw new ServiceException("任务标题包含非法字符");
        }
        return value;
    }

    private LocalDateTime normalizeRemindTime(LocalDateTime remindTime)
    {
        if (remindTime == null)
        {
            return null;
        }
        if (remindTime.isBefore(LocalDateTime.now()))
        {
            throw new ServiceException("提醒时间必须晚于当前时间");
        }
        return remindTime;
    }

    /** 卡片消息 content：{"type":"task","taskId":..,"title":..,"remindTime":"yyyy-MM-dd HH:mm"}。 */
    private String buildCardContent(ImGroupTask task)
    {
        try
        {
            Map<String, Object> content = new LinkedHashMap<>();
            content.put("type", "task");
            content.put("taskId", task.getId());
            content.put("title", task.getTitle());
            if (task.getRemindTime() != null)
            {
                content.put("remindTime", REMIND_FORMATTER.format(task.getRemindTime()));
            }
            return objectMapper.writeValueAsString(content);
        }
        catch (Exception exception)
        {
            throw new ServiceException("任务卡片内容序列化失败");
        }
    }

    /** 推送目标 = 当期在群成员（事务内快照；退群/被踢成员不再收到后续事件）。 */
    private void publishTaskEvent(String event, ImGroup group, ImGroupTask task, Long actorUserId,
                                  int total, int confirmedCount)
    {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("title", task.getTitle());
        data.put("total", total);
        data.put("confirmedCount", confirmedCount);
        data.put("pendingCount", total - confirmedCount);
        publishTaskEvent(event, group, task, actorUserId, data);
    }

    private void publishTaskEvent(String event, ImGroup group, ImGroupTask task, Long actorUserId,
                                  Map<String, Object> data)
    {
        ImCollabEventVO payload = new ImCollabEventVO();
        payload.setGroupId(group.getId());
        payload.setEvent(event);
        payload.setTaskId(task.getId());
        payload.setActorUserId(actorUserId);
        payload.setData(data);
        List<Long> targets = localMembers(group.getId());
        if (federation.isEnabled())
        {
            // 仅给当前仍可见卡片的成员推送提醒和进度，禁止向后加入的用户泄露任务内容。
            var hidden = taskMapper.hiddenRecipients(group.getId(),task.getId());
            targets = targets.stream().filter(id -> !hidden.contains(id)).toList();
        }
        eventPublisher.publishEvent(new ImCollabEvent(payload, targets));
    }

    private List<Long> localMembers(Long groupId)
    {
        return memberMapper.selectActiveMemberIds(groupId).stream()
                .filter(id -> !ImFederationStore.isShadowId(id))
                .toList();
    }

    private ImGroupTaskVO buildDetail(ImGroupTask task, Long viewerId, List<ImTaskConfirmVO> confirms)
    {
        ImGroupTaskVO view = new ImGroupTaskVO();
        view.setTaskId(task.getId());
        view.setGroupId(task.getGroupId());
        view.setCreatorId(task.getCreatorId());
        view.setCreatorName(resolveDisplayName(task.getGroupId(), task.getCreatorId()));
        view.setTitle(task.getTitle());
        view.setDescription(task.getDescription());
        view.setRemindTime(task.getRemindTime());
        view.setRemindSent(Boolean.TRUE.equals(task.getRemindSent()));
        view.setStatus(task.getStatus());
        view.setCreateTime(task.getCreateTime());
        view.setItems(itemViews(task.getId(), confirms));
        view.setItemDoneCount((int) view.getItems().stream().filter(ImGroupTaskItemVO::isDone).count());
        view.setConfirms(new ArrayList<>(confirms));
        view.setTotal(confirms.size());
        int confirmedCount = (int) confirms.stream().filter(item -> Boolean.TRUE.equals(item.getConfirmed())).count();
        view.setConfirmedCount(confirmedCount);
        view.setPendingCount(confirms.size() - confirmedCount);
        confirms.stream()
                .filter(item -> Objects.equals(item.getUserId(), viewerId))
                .findFirst()
                .ifPresentOrElse(
                        mine -> view.setMyConfirmed(Boolean.TRUE.equals(mine.getConfirmed())),
                        () -> view.setMyConfirmed(null));
        return view;
    }

    /** 负责人和完成人都在确认名单内，名字直接取自名单。 */
    private List<ImGroupTaskItemVO> itemViews(Long taskId, List<ImTaskConfirmVO> confirms)
    {
        List<ImGroupTaskItem> items = itemMapper.selectItems(taskId);
        if (items.isEmpty())
        {
            return List.of();
        }
        Map<Long, String> names = new HashMap<>();
        confirms.forEach(member -> names.put(member.getUserId(), member.getDisplayName()));
        return items.stream().map(item ->
        {
            ImGroupTaskItemVO view = new ImGroupTaskItemVO();
            view.setItemId(item.getId());
            view.setContent(item.getContent());
            view.setAssigneeId(item.getAssigneeId());
            view.setAssigneeName(names.get(item.getAssigneeId()));
            view.setDone(item.getDoneBy() != null);
            view.setDoneBy(item.getDoneBy());
            view.setDoneByName(names.get(item.getDoneBy()));
            view.setDoneTime(item.getDoneTime());
            return view;
        }).toList();
    }

    /** 群内展示名：群昵称优先，回退平台昵称/账号。 */
    public String resolveDisplayName(Long groupId, Long userId)
    {
        ImGroupMember member = memberMapper.selectMember(groupId, userId);
        if (member != null && member.getGroupNickname() != null && !member.getGroupNickname().isBlank())
        {
            return member.getGroupNickname();
        }
        if (ImFederationStore.isShadowId(userId)) return groupService.resolveNickName(userId);
        ImUserVO user = userMapper.selectAvailableUserById(userId);
        return user != null && user.getNickName() != null && !user.getNickName().isBlank()
                ? user.getNickName() : "用户" + userId;
    }
}
