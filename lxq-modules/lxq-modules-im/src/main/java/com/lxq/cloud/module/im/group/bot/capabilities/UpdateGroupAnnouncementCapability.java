package com.lxq.cloud.module.im.group.bot.capabilities;

import com.lxq.cloud.module.im.group.bot.ImGroupBotCapability;
import com.lxq.cloud.module.im.group.service.ImGroupService;
import com.lxq.cloud.module.im.group.vo.ImGroupAnnouncementVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 群机器人内置能力：修改或清空当前群公告（由 ImGroupService 自动校验群主/管理员权限）。
 */
@Component
@RequiredArgsConstructor
public class UpdateGroupAnnouncementCapability implements ImGroupBotCapability
{
    private final ImGroupService groupService;

    @Override
    public String name()
    {
        return "update_group_announcement";
    }

    @Override
    public String displayLabel()
    {
        return "修改群公告";
    }

    @Override
    public String description()
    {
        return "修改当前群的群公告内容（仅群主或管理员发出的指令可生效，普通成员请求会被权限拦截）。";
    }

    @Override
    public String inputSchemaJson()
    {
        return """
                {
                  "type": "object",
                  "properties": {
                    "content": {
                      "type": "string",
                      "description": "新的群公告正文（最多2000字；传空字符串表示清空群公告）"
                    }
                  },
                  "required": ["content"]
                }
                """;
    }

    @Override
    public String execute(BotActionContext context, Map<String, Object> arguments)
    {
        String content = BotArgParser.str(arguments, "content");
        try
        {
            ImGroupAnnouncementVO updated = groupService.updateAnnouncement(
                    context.triggerUserId(), context.groupId(), content);
            if (context.shared()) return "群公告已保存，已提交跨站同步。";
            if (updated.getContent() == null || updated.getContent().isBlank())
            {
                return "群公告已清空并同步给全体成员。";
            }
            return "群公告已更新为：「" + updated.getContent() + "」，已实时推送给全体成员。";
        }
        catch (Exception ex)
        {
            return "修改群公告失败：" + ex.getMessage();
        }
    }
}
