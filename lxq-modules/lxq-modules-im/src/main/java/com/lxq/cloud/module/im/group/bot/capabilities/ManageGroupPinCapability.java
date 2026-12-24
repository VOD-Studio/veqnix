package com.lxq.cloud.module.im.group.bot.capabilities;

import com.lxq.cloud.module.im.group.bot.ImGroupBotCapability;
import com.lxq.cloud.module.im.group.service.ImGroupPinService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 群机器人内置能力：置顶或取消置顶当前群内的某条消息（支持自动识别用户引用的消息；由 ImGroupPinService 校验群主/管理员权限）。
 */
@Component
@RequiredArgsConstructor
public class ManageGroupPinCapability implements ImGroupBotCapability
{
    private final ImGroupPinService pinService;

    @Override
    public String name()
    {
        return "manage_group_pin";
    }

    @Override
    public String displayLabel()
    {
        return "置顶或取消置顶群消息";
    }

    @Override
    public String description()
    {
        return "将当前群内某条消息设为群置顶或取消置顶（仅群主和管理员可用）。"
                + "如果用户引用了一条消息并让你“置顶这条消息”，messageId 可省略，工具会自动置顶被引用的消息。";
    }

    @Override
    public String inputSchemaJson()
    {
        return """
                {
                  "type": "object",
                  "properties": {
                    "action": {
                      "type": "string",
                      "enum": ["pin", "unpin"],
                      "description": "pin=置顶（默认），unpin=取消置顶"
                    },
                    "messageId": {
                      "type": "integer",
                      "description": "目标消息ID；若用户引用了目标消息则可省略"
                    }
                  }
                }
                """;
    }

    @Override
    public String execute(BotActionContext context, Map<String, Object> arguments)
    {
        String action = BotArgParser.str(arguments, "action").toLowerCase();
        if (action.isEmpty()) action = "pin";
        Long messageId = BotArgParser.longVal(arguments, "messageId", context.quotedMsgId());
        if (messageId == null || messageId <= 0)
        {
            return "置顶操作失败：未指定目标消息，你可以先引用要置顶的那条消息再 @ 我。";
        }
        try
        {
            if (context.shared())
            {
                if (!"pin".equals(action) && !"unpin".equals(action)) return "置顶操作类型无效。";
                pinService.changeSharedPin(context.triggerUserId(), context.groupId(), messageId, "pin".equals(action));
                return "已提交跨站" + ("pin".equals(action) ? "置顶" : "取消置顶") + "，等待同步。";
            }
            if ("unpin".equals(action))
            {
                pinService.unpin(context.triggerUserId(), context.groupId(), messageId);
                return "已取消该消息（msgId=" + messageId + "）的群置顶。";
            }
            pinService.pin(context.triggerUserId(), context.groupId(), messageId);
            return "已将该消息（msgId=" + messageId + "）设为群置顶，全员可见。";
        }
        catch (Exception ex)
        {
            return "群置顶操作失败：" + ex.getMessage();
        }
    }
}
