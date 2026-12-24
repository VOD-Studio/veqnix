package com.lxq.cloud.module.im.group.bot.capabilities;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.lxq.cloud.module.im.collab.entity.ImGroupTask;
import com.lxq.cloud.module.im.collab.entity.ImGroupVote;
import com.lxq.cloud.module.im.collab.mapper.ImGroupTaskMapper;
import com.lxq.cloud.module.im.collab.mapper.ImGroupVoteMapper;
import com.lxq.cloud.module.im.collab.service.ImGroupTaskService;
import com.lxq.cloud.module.im.collab.service.ImGroupVoteService;
import com.lxq.cloud.module.im.collab.vo.ImGroupTaskVO;
import com.lxq.cloud.module.im.collab.vo.ImGroupVoteVO;
import com.lxq.cloud.module.im.collab.vo.ImVoteOptionVO;
import com.lxq.cloud.module.im.group.bot.ImGroupBotCapability;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 群机器人内置能力：查看当前群内最近的群任务确认进度与群投票统计结果。
 */
@Component
@RequiredArgsConstructor
public class ListGroupCollabCapability implements ImGroupBotCapability
{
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
        return "查询当前群内最近的群任务（含 taskId、确认进度、未确认人数）和群投票（含 voteId、状态、各选项票数统计）。";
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
                      "description": "查询类型：all(全部，默认) / task(仅群任务) / vote(仅群投票)"
                    }
                  }
                }
                """;
    }

    @Override
    public String execute(BotActionContext context, Map<String, Object> arguments)
    {
        String kind = BotArgParser.str(arguments, "kind").toLowerCase();
        if (kind.isEmpty()) kind = "all";

        StringBuilder sb = new StringBuilder();
        if ("all".equals(kind) || "task".equals(kind))
        {
            List<ImGroupTask> tasks = context.shared() ? taskMapper.sharedBotTasks(context.groupId(), null)
                    : taskMapper.selectList(new LambdaQueryWrapper<ImGroupTask>()
                    .eq(ImGroupTask::getGroupId, context.groupId())
                    .eq(ImGroupTask::getDelFlag, "0")
                    .orderByDesc(ImGroupTask::getId)
                    .last("LIMIT 8"));
            sb.append("【群任务】\n");
            if (tasks.isEmpty())
            {
                sb.append("暂无群任务。\n");
            }
            else
            {
                for (ImGroupTask t : tasks)
                {
                    try
                    {
                        ImGroupTaskVO detail = taskService.detail(context.triggerUserId(), context.groupId(), t.getId());
                        String st = detail.getStatus() == 0 ? "进行中" : (detail.getStatus() == 1 ? "已完结" : "已取消");
                        sb.append("- taskId=").append(detail.getTaskId())
                                .append(" 「").append(detail.getTitle()).append("」[").append(st).append("]")
                                .append(" 已确认 ").append(detail.getConfirmedCount()).append("/").append(detail.getTotal()).append(" 人\n");
                    }
                    catch (Exception ignored)
                    {
                    }
                }
            }
        }

        if ("all".equals(kind) || "vote".equals(kind))
        {
            List<ImGroupVote> votes = context.shared() ? voteMapper.sharedBotVotes(context.groupId(),null)
                    : voteMapper.selectList(new LambdaQueryWrapper<ImGroupVote>()
                    .eq(ImGroupVote::getGroupId, context.groupId())
                    .eq(ImGroupVote::getDelFlag, "0")
                    .orderByDesc(ImGroupVote::getId)
                    .last("LIMIT 8"));
            sb.append("【群投票】\n");
            if (votes.isEmpty())
            {
                sb.append("暂无群投票。\n");
            }
            else
            {
                for (ImGroupVote v : votes)
                {
                    try
                    {
                        ImGroupVoteVO detail = voteService.detail(context.triggerUserId(), context.groupId(), v.getId());
                        String st = detail.getStatus() == 0 ? "投票中" : "已截止";
                        String stats = detail.getOptions() == null ? "" : detail.getOptions().stream()
                                .map(ImVoteOptionVO::getContent)
                                .limit(6)
                                .collect(Collectors.joining(" / "));
                        if (detail.getOptions() != null && !detail.getOptions().isEmpty())
                        {
                            stats = detail.getOptions().stream()
                                    .map(o -> o.getContent() + "(" + o.getBallotCount() + "票)")
                                    .collect(Collectors.joining("，"));
                        }
                        sb.append("- voteId=").append(detail.getVoteId())
                                .append(" 「").append(detail.getTitle()).append("」[").append(st).append("] ")
                                .append(stats).append('\n');
                    }
                    catch (Exception ignored)
                    {
                    }
                }
            }
        }
        return sb.toString().trim();
    }
}
