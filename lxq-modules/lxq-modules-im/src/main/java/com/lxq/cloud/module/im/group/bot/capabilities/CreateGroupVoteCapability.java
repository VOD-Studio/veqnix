package com.lxq.cloud.module.im.group.bot.capabilities;

import com.lxq.cloud.module.im.collab.dto.CreateGroupVoteRequest;
import com.lxq.cloud.module.im.collab.entity.ImGroupVote;
import com.lxq.cloud.module.im.collab.service.ImGroupVoteService;
import com.lxq.cloud.module.im.collab.vo.ImGroupVoteVO;
import com.lxq.cloud.module.im.group.bot.ImGroupBotCapability;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 群机器人内置能力：在当前群发起交互式群投票卡片（msg_type=11），全员实时可见可投票。
 */
@Component
@RequiredArgsConstructor
public class CreateGroupVoteCapability implements ImGroupBotCapability
{
    private final ImGroupVoteService voteService;

    @Override
    public String name()
    {
        return "create_group_vote";
    }

    @Override
    public String displayLabel()
    {
        return "发起群投票";
    }

    @Override
    public String description()
    {
        return "在当前群聊中直接发布一个真实的群投票卡片（群成员可直接点击卡片参与投票）。"
                + "当用户要求发起/发布群投票时必须直接调用本工具执行，不要推脱或让用户手动操作。"
                + "如果用户说“选项你自己定”，请主动设计 3~6 个贴合语境、简洁有趣的选项后直接调用本工具。";
    }

    @Override
    public String inputSchemaJson()
    {
        return """
                {
                  "type": "object",
                  "properties": {
                    "title": {
                      "type": "string",
                      "description": "投票标题（1~60个字符），例如：中午吃什么"
                    },
                    "options": {
                      "type": "array",
                      "items": { "type": "string" },
                      "minItems": 2,
                      "maxItems": 10,
                      "description": "投票选项列表（2~10个，每项1~60字）"
                    },
                    "mode": {
                      "type": "integer",
                      "enum": [1, 2],
                      "description": "投票模式：1=单选（默认），2=多选"
                    },
                    "endTime": {
                      "type": "string",
                      "description": "可选截止时间，格式 yyyy-MM-dd HH:mm（不填则手动截止）"
                    }
                  },
                  "required": ["title", "options"]
                }
                """;
    }

    @Override
    public String execute(BotActionContext context, Map<String, Object> arguments)
    {
        String title = BotArgParser.str(arguments, "title");
        List<String> options = BotArgParser.stringList(arguments, "options");
        Integer mode = BotArgParser.intVal(arguments, "mode", ImGroupVote.MODE_SINGLE);
        LocalDateTime endTime = BotArgParser.dateTime(arguments, "endTime");

        if (title.isBlank())
        {
            return "发起投票失败：缺少投票标题。";
        }
        if (options.size() < 2)
        {
            return "发起投票失败：至少需要提供 2 个选项。";
        }
        if (options.size() > 10)
        {
            return "投票最多10个选项，请精简后再试。";
        }

        CreateGroupVoteRequest req = new CreateGroupVoteRequest();
        req.setFederated(context.shared());
        req.setTitle(title.length() > 60 ? title.substring(0, 60) : title);
        req.setMode(mode != null && mode == ImGroupVote.MODE_MULTI ? ImGroupVote.MODE_MULTI : ImGroupVote.MODE_SINGLE);
        req.setOptions(options.stream().map(o -> o.length() > 60 ? o.substring(0, 60) : o).toList());
        if (!BotArgParser.str(arguments, "endTime").isBlank() && (endTime == null || !endTime.isAfter(LocalDateTime.now())))
            return "投票未发布，请指定有效的未来截止时间。";
        if (endTime != null)
        {
            req.setEndTime(endTime);
        }

        try
        {
            ImGroupVoteVO created = voteService.create(context.triggerUserId(), context.groupId(), req);
            return "群投票已成功发布到群聊！voteId=" + created.getVoteId()
                    + "，标题：「" + created.getTitle() + "」"
                    + "，模式：" + (Objects.equals(created.getMode(), ImGroupVote.MODE_MULTI) ? "多选" : "单选")
                    + "，选项：" + String.join(" / ", req.getOptions())
                    + "。卡片已经发送到群里，大家可以直接点击投票。";
        }
        catch (Exception ex)
        {
            return "发起群投票失败：" + ex.getMessage();
        }
    }

    private static final class Objects
    {
        static boolean equals(Object a, Object b)
        {
            return java.util.Objects.equals(a, b);
        }
    }
}
