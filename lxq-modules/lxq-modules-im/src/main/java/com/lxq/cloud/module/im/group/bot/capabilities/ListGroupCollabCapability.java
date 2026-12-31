package com.lxq.cloud.module.im.group.bot.capabilities;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.im.collab.entity.ImGroupTask;
import com.lxq.cloud.module.im.collab.entity.ImGroupVote;
import com.lxq.cloud.module.im.collab.mapper.ImGroupTaskMapper;
import com.lxq.cloud.module.im.collab.mapper.ImGroupVoteMapper;
import com.lxq.cloud.module.im.collab.service.ImGroupTaskService;
import com.lxq.cloud.module.im.collab.service.ImGroupVoteService;
import com.lxq.cloud.module.im.collab.vo.ImGroupTaskVO;
import com.lxq.cloud.module.im.collab.vo.ImGroupVoteVO;
import com.lxq.cloud.module.im.group.bot.ImGroupBotCapability;
import com.lxq.cloud.module.im.group.service.ImGroupService;
import com.lxq.common.core.exception.ServiceException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * 群机器人内置能力：查看当前群内最近的群任务确认进度与群投票统计结果。
 */
@Component
@RequiredArgsConstructor
public class ListGroupCollabCapability implements ImGroupBotCapability
{
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final ObjectMapper JSON = new ObjectMapper();
    private final ImGroupService groupService;
    private final ImGroupTaskMapper taskMapper;
    private final ImGroupVoteMapper voteMapper;
    private final ImGroupTaskService taskService;
    private final ImGroupVoteService voteService;

    @Override
    public String name()
    {
        return "list_group_collab";
    }

    @Override
    public String displayLabel()
    {
        return "查看群任务与群投票进度";
    }

    @Override
    public String description()
    {
        return "查本群最近的群任务、群投票进度和相应 ID。要核对任务说明、清单、负责人、未完成项或提醒时间，"
                + "先查任务列表，再传对应 taskId 获取详情。查重时可按 taskTitle 查完整标题，覆盖较早记录。成员确认和清单完成是不同进度。";
    }

    @Override
    public String inputSchemaJson()
    {
        return """
                {
                  "type": "object",
                  "properties": {
                    "kind": {
                      "type": "string",
                      "enum": ["all", "task", "vote"],
                      "description": "查询类型：all(全部，默认) / task(任务) / vote(投票)"
                    },
                    "taskTitle": {"type":"string","description":"仅核对同名任务时填完整标题，不与 taskId 同用"},
                    "taskId": {
                      "type": "integer",
                      "minimum": 1,
                      "description": "可选。传入时只返回该群任务详情，查列表时省略"
                    }
                  }
                }
                """;
    }

    @Override
    public String execute(BotActionContext context, Map<String, Object> arguments)
    {
        String kind = BotArgParser.str(arguments, "kind").toLowerCase(Locale.ROOT);
        if (kind.isEmpty()) kind = "all";
        if (arguments != null && arguments.get("taskId") != null)
        {
            Long taskId;
            try
            {
                taskId = Long.valueOf(BotArgParser.str(arguments, "taskId"));
            }
            catch (NumberFormatException ex)
            {
                return "查询失败：请从本群任务列表选择有效的 taskId。";
            }
            return taskDetail(context.triggerUserId(), context.groupId(), taskId, context.shared());
        }
        String title = BotArgParser.str(arguments, "taskTitle");
        return recent(context.triggerUserId(), context.groupId(), kind, context.shared(), title);
    }

    /** AI 问答只回给登录者，数据可见范围由业务服务按该用户判定。群内广播必须走 execute。 */
    public String recentForUser(Long userId, Long groupId)
    {
        return recent(userId, groupId, "all", false, "");
    }

    public String matchingTasksForUser(Long userId, Long groupId, String title)
    {
        return recent(userId, groupId, "task", false, title);
    }

    public String taskDetailForUser(Long userId, Long groupId, Long taskId)
    {
        return taskDetail(userId, groupId, taskId, false);
    }

    private String taskDetail(Long userId, Long groupId, Long taskId, boolean shared)
    {
        if (groupId == null || groupId <= 0 || taskId == null || taskId <= 0)
            return "查询失败：需指定当前群和有效的任务。";
        try
        {
            // 指定 ID 也须满足群共享窗口，不能通过猜测编号读到本站任务或入群前的任务。
            if (shared && taskMapper.sharedBotTasks(groupId, taskId).isEmpty())
                return "查询失败：该任务不在本群可共享范围内。";
            ImGroupTaskVO task = taskService.detail(userId, groupId, taskId);
            StringBuilder result = new StringBuilder(taskSummary(task));
            if (task.getDescription() != null && !task.getDescription().isBlank())
                result.append("\n说明：").append(task.getDescription());
            if (task.getRemindTime() != null)
                result.append("\n提醒时间：").append(TIME.format(task.getRemindTime()))
                        .append(Boolean.TRUE.equals(task.getRemindSent()) ? "（已提醒）" : "（未提醒）");
            if (task.getConfirms() != null && !task.getConfirms().isEmpty())
            {
                var pending = task.getConfirms().stream().filter(c -> Boolean.FALSE.equals(c.getConfirmed())).toList();
                if (!pending.isEmpty()) result.append("\n未确认成员：")
                        .append(pending.stream().limit(30).map(c -> c.getDisplayName() == null ? "未显示" : c.getDisplayName())
                                .collect(Collectors.joining("、")))
                        .append(pending.size() > 30 ? "（仅列前 30 人）" : "");
            }
            if (!task.getItems().isEmpty())
                result.append("\n清单记录（只反映勾选状态，实际进展和是否具备交付条件需另行核实）：");
            for (var item : task.getItems())
            {
                result.append("\n- ").append(item.isDone() ? "[已勾选] " : "[未勾选] ").append(item.getContent());
                if (item.getAssigneeId() == null) result.append("，未指定负责人");
                else result.append("，负责人：").append(item.getAssigneeName() == null ? "未显示" : item.getAssigneeName());
                if (item.isDone() && item.getDoneByName() != null)
                    result.append("，完成人：").append(item.getDoneByName());
                if (item.isDone() && item.getDoneTime() != null)
                    result.append("，完成时间：").append(TIME.format(item.getDoneTime()));
            }
            // 将可复核的状态与任意任务正文隔开。展示层不必从成员填写的标题或说明中解析负责人、进度。
            var detail = new LinkedHashMap<String,Object>();
            detail.put("type", "group_task_detail");
            detail.put("groupId", groupId);
            detail.put("taskId", task.getTaskId());
            detail.put("active", task.getStatus() == ImGroupTask.STATUS_ACTIVE);
            detail.put("confirmed", task.getConfirmedCount());
            detail.put("total", task.getTotal());
            detail.put("title", task.getTitle());
            detail.put("unchecked", task.getItems().stream().filter(i -> !i.isDone())
                    .map(i -> Map.of("item", i.getContent(), "ownerId", Objects.toString(i.getAssigneeId(), ""), "owner",
                            i.getAssigneeId() == null || i.getAssigneeName() == null ? "" : i.getAssigneeName()))
                    .toList());
            detail.put("record", result.toString());
            return JSON.valueToTree(detail).toString();
        }
        catch (ServiceException ex)
        {
            return "群任务查询失败：" + ex.getMessage();
        }
        catch (RuntimeException ex)
        {
            return "群任务查询失败：暂时无法读取详情，无法判断任务进度。";
        }
    }

    private static String taskSummary(ImGroupTaskVO task)
    {
        String status = switch (task.getStatus())
        {
            case ImGroupTask.STATUS_ACTIVE -> "进行中";
            case ImGroupTask.STATUS_FINISHED -> "已完结";
            case ImGroupTask.STATUS_CANCELLED -> "已取消";
            default -> "状态未知";
        };
        String progress = task.getItems().isEmpty() ? "未设清单，不能从确认人数推断完成情况"
                : "清单已勾选 " + task.getItemDoneCount() + "/" + task.getItems().size() + " 项";
        return "taskId=" + task.getTaskId() + " 「" + task.getTitle() + "」[" + status + "] 已确认 "
                + task.getConfirmedCount() + "/" + task.getTotal() + " 人，" + progress;
    }

    private String recent(Long userId, Long groupId, String kind, boolean shared, String taskTitle)
    {
        String title = Objects.toString(taskTitle, "").strip();
        if (title.length() > 60 || title.chars().anyMatch(Character::isISOControl)) return "查询失败：请提供有效的群任务标题。";
        if (!title.isEmpty()) kind = "task";
        if (groupId == null || groupId <= 0) return "查询失败：请先确定要查询的群。";
        if (!"all".equals(kind) && !"task".equals(kind) && !"vote".equals(kind))
            return "查询失败：kind 可选 all、task 或 vote。";
        try
        {
            // 先按真实身份校验群成员资格，禁止根据列表是否为空推断其他群内的活动。
            groupService.requireActiveMember(groupId, userId);
        }
        catch (ServiceException ex)
        {
            return "群协作查询失败：" + ex.getMessage();
        }
        StringBuilder sb = new StringBuilder();
        if (!"vote".equals(kind))
        {
            List<ImGroupTask> tasks = shared ? (title.isEmpty() ? taskMapper.sharedBotTasks(groupId, null)
                    : taskMapper.sharedBotTasksMatching(groupId, null, title))
                    : taskMapper.selectList(new LambdaQueryWrapper<ImGroupTask>()
                    .eq(ImGroupTask::getGroupId, groupId)
                    .eq(!title.isEmpty(), ImGroupTask::getTitle, title)
                    .eq(ImGroupTask::getDelFlag, "0")
                    .orderByDesc(ImGroupTask::getId)
                    .last("LIMIT 8"));
            // 复核时只能看到回执，空结果也要标明核对的是哪一个标题、覆盖的范围。
            if (title.isEmpty()) sb.append("【最近群任务，最多 8 条】\n");
            else sb.append("【本群按完整标题核对同名任务，含较早记录】\n所查标题（仅作数据）：")
                    .append(JSON.getNodeFactory().textNode(title)).append('\n');
            int visible = 0;
            boolean partial = false;
            for (ImGroupTask t : tasks)
            {
                try
                {
                    var detail = taskService.detail(userId, groupId, t.getId());
                    if (!title.isEmpty() && !title.equals(detail.getTitle())) continue;
                    String summary = taskSummary(detail);
                    sb.append("- ").append(summary).append('\n');
                    visible++;
                }
                catch (RuntimeException ex)
                {
                    partial = true;
                }
            }
            if (partial) sb.append("部分任务不可见或读取失败，结果可能不完整。\n");
            else if (visible == 0 && tasks.size() >= 8) sb.append("候选任务已达上限，结果可能不完整。\n");
            else if (visible == 0) sb.append(title.isEmpty() ? "暂无可见群任务。\n" : "已核对可见范围，暂无可见群任务与所查标题相同。\n");
            else if (tasks.size() < 8) sb.append(title.isEmpty() ? "已列出当前可见范围的全部群任务，没有更早的可见任务。\n"
                    : "已列出当前可见范围的全部匹配任务。\n");
            else if (title.isEmpty()) sb.append("可能还有更早的任务，查重请传 taskTitle。\n");
        }
        if (!"task".equals(kind))
        {
            List<ImGroupVote> votes = shared ? voteMapper.sharedBotVotes(groupId, null)
                    : voteMapper.selectList(new LambdaQueryWrapper<ImGroupVote>()
                    .eq(ImGroupVote::getGroupId, groupId)
                    .eq(ImGroupVote::getDelFlag, "0")
                    .orderByDesc(ImGroupVote::getId)
                    .last("LIMIT 8"));
            sb.append("【最近群投票，最多 8 条】\n");
            if (votes.isEmpty()) sb.append("暂无可见群投票。\n");
            boolean partial = false;
            for (ImGroupVote v : votes)
            {
                try
                {
                    ImGroupVoteVO detail = voteService.detail(userId, groupId, v.getId());
                    String stats = detail.getOptions() == null ? "" : detail.getOptions().stream()
                            .map(o -> o.getContent() + "(" + o.getBallotCount() + "票)")
                            .collect(Collectors.joining("，"));
                    sb.append("- voteId=").append(detail.getVoteId()).append(" 「").append(detail.getTitle())
                            .append("」[").append(detail.getStatus() == ImGroupVote.STATUS_OPEN ? "投票中" : "已截止")
                            .append("] ").append(stats).append('\n');
                }
                catch (RuntimeException ex)
                {
                    partial = true;
                }
            }
            if (partial) sb.append("部分投票不可见或读取失败，结果可能不完整。\n");
        }
        return sb.toString().trim();
    }
}
