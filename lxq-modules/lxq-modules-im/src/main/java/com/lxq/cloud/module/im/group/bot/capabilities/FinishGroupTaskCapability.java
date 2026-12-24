package com.lxq.cloud.module.im.group.bot.capabilities;

import com.lxq.cloud.module.im.collab.service.ImGroupTaskService;
import com.lxq.cloud.module.im.collab.vo.ImGroupTaskVO;
import com.lxq.cloud.module.im.group.bot.ImGroupBotCapability;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 群机器人内置能力：完结或取消当前群的指定群任务（由系统自动校验任务创建者权限）。
 */
@Component
@RequiredArgsConstructor
public class FinishGroupTaskCapability implements ImGroupBotCapability
{
    private final ImGroupTaskService taskService;

    @Override
    public String name()
    {
        return "finish_group_task";
    }

    @Override
    public String displayLabel()
    {
        return "完结或取消群任务";
    }

    @Override
    public String description()
    {
        return "完结或取消当前群内某个进行中的群任务（需传入 taskId，可先调用 list_group_collab 获取）。仅任务创建者有权限操作。";
    }

    @Override
    public String inputSchemaJson()
    {
        return """
                {
                  "type": "object",
                  "properties": {
                    "taskId": {
                      "type": "integer",
                      "description": "群任务 ID"
                    },
                    "cancel": {
                      "type": "boolean",
                      "description": "false=完结任务（默认），true=取消任务"
                    }
                  },
                  "required": ["taskId"]
                }
                """;
    }

    @Override
    public String execute(BotActionContext context, Map<String, Object> arguments)
    {
        Long taskId = BotArgParser.longVal(arguments, "taskId", null);
        boolean cancel = BotArgParser.boolVal(arguments, "cancel", false);
        if (taskId == null || taskId <= 0)
        {
            return "操作群任务失败：缺少合法的 taskId。";
        }
        try
        {
            ImGroupTaskVO updated = taskService.finish(context.triggerUserId(), context.groupId(), taskId, cancel, context.shared());
            return "群任务「" + updated.getTitle() + "」（taskId=" + taskId + "）已" + (cancel ? "取消" : "完结") + "。";
        }
        catch (Exception ex)
        {
            return "操作群任务失败：" + ex.getMessage();
        }
    }
}
