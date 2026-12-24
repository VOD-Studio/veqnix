package com.lxq.cloud.module.im.group.bot.capabilities;

import com.lxq.cloud.module.im.collab.service.ImGroupVoteService;
import com.lxq.cloud.module.im.collab.vo.ImGroupVoteVO;
import com.lxq.cloud.module.im.group.bot.ImGroupBotCapability;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 群机器人内置能力：手动截止当前群的指定群投票（由系统自动校验发起人权限）。
 */
@Component
@RequiredArgsConstructor
public class CloseGroupVoteCapability implements ImGroupBotCapability
{
    private final ImGroupVoteService voteService;
    private final com.lxq.cloud.module.im.collab.mapper.ImGroupVoteMapper votes;

    @Override
    public String name()
    {
        return "close_group_vote";
    }

    @Override
    public String displayLabel()
    {
        return "截止群投票";
    }

    @Override
    public String description()
    {
        return "手动截止当前群内某个进行中的群投票（需传入 voteId，可先调用 list_group_collab 获取）。仅投票发起人有权限截止。";
    }

    @Override
    public String inputSchemaJson()
    {
        return """
                {
                  "type": "object",
                  "properties": {
                    "voteId": {
                      "type": "integer",
                      "description": "要截止的群投票 ID"
                    }
                  },
                  "required": ["voteId"]
                }
                """;
    }

    @Override
    public String execute(BotActionContext context, Map<String, Object> arguments)
    {
        Long voteId = BotArgParser.longVal(arguments, "voteId", null);
        if (voteId == null || voteId <= 0)
        {
            return "截止投票失败：缺少合法的 voteId。";
        }
        try
        {
            if (context.shared() && votes.sharedBotVotes(context.groupId(),voteId).isEmpty())
                return "该投票不在跨站共享范围内。";
            ImGroupVoteVO closed = voteService.close(context.triggerUserId(), context.groupId(), voteId);
            return "群投票「" + closed.getTitle() + "」（voteId=" + voteId + "）已成功截止，结果已同步全员。";
        }
        catch (Exception ex)
        {
            return "截止群投票失败：" + ex.getMessage();
        }
    }
}
