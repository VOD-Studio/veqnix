package com.lxq.cloud.module.im.group.bot.capabilities;

import com.lxq.cloud.module.im.collab.dto.CreateGroupTaskRequest;
import com.lxq.cloud.module.im.collab.service.ImGroupTaskService;
import com.lxq.cloud.module.im.collab.vo.ImGroupTaskVO;
import com.lxq.cloud.module.im.group.bot.ImGroupBotCapability;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.Map;

/**
 * 群机器人内置能力：在当前群发布交互式群任务卡片（msg_type=10），支持全员确认跟踪与定时提醒。
 */
@Component
@RequiredArgsConstructor
public class CreateGroupTaskCapability implements ImGroupBotCapability
{
    private final ImGroupTaskService taskService;

    @Override
    public String name()
    {
        return "create_group_task";
    }

    @Override
    public String displayLabel()
    {
        return "发布群任务";
    }

    @Override
    public String description()
    {
        return "在当前群聊中直接发布一个真实的群任务卡片（附带全员确认名单和可选定时提醒）。"
                + "当用户要求发布/创建群任务、群通知确认或待办确认时必须直接调用本工具执行。";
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
                      "description": "任务标题（1~60个字符），例如：今晚8点前提交周报"
                    },
                    "description": {
                      "type": "string",
                      "description": "可选任务详细说明（最多500字）"
                    },
                    "remindTime": {
                      "type": "string",
                      "description": "可选定时提醒时间，格式 yyyy-MM-dd HH:mm（须晚于当前时间）"
                    }
                  },
                  "required": ["title"]
                }
                """;
    }

    @Override
    public String execute(BotActionContext context, Map<String, Object> arguments)
    {
        String title = BotArgParser.str(arguments, "title");
        String description = BotArgParser.str(arguments, "description");
        LocalDateTime remindTime = BotArgParser.dateTime(arguments, "remindTime");
        if (title.isBlank())
        {
            return "发布群任务失败：缺少任务标题。";
        }

        CreateGroupTaskRequest req = new CreateGroupTaskRequest();
        req.setFederated(context.shared());
        req.setTitle(title.length() > 60 ? title.substring(0, 60) : title);
        req.setDescription(description.length() > 500 ? description.substring(0, 500) : description);
        if (!BotArgParser.str(arguments, "remindTime").isBlank() && (remindTime == null || !remindTime.isAfter(LocalDateTime.now())))
            return "任务未发布，请指定有效的未来提醒时间。";
        if (remindTime != null)
        {
            req.setRemindTime(remindTime);
        }

        try
        {
            ImGroupTaskVO created = taskService.create(context.triggerUserId(), context.groupId(), req);
            if (context.shared()) return "群任务「" + created.getTitle() + "」已提交跨站同步，taskId="
                    + created.getTaskId() + "，待确认人数：" + created.getTotal() + " 人。";
            return "群任务已成功发布到群聊！taskId=" + created.getTaskId()
                    + "，标题：「" + created.getTitle() + "」"
                    + (req.getDescription().isEmpty() ? "" : "，说明：" + req.getDescription())
                    + "，待确认人数：" + created.getTotal() + " 人。任务卡片已发送到群里，大家可以直接点“我确认”。";
        }
        catch (Exception ex)
        {
            return "发布群任务失败：" + ex.getMessage();
        }
    }
}
