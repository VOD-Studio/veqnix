package com.lxq.cloud.module.im.group.controller;

import com.lxq.cloud.module.im.bot.service.ImGlobalBotService;
import com.lxq.cloud.module.im.group.bot.ImGroupBotAiGateway;
import com.lxq.cloud.module.im.group.service.GroupBotActivity;
import com.lxq.cloud.module.im.group.service.GroupBotActivity.Options;
import com.lxq.cloud.module.im.group.service.ImGroupBotService;
import com.lxq.cloud.module.im.group.service.ImGroupMessageService;
import com.lxq.cloud.module.im.group.service.ImGroupService;
import com.lxq.cloud.module.im.service.ImConversationService;
import com.lxq.cloud.module.im.service.ImMessageService;
import com.lxq.common.core.domain.R;
import com.lxq.common.core.exception.ServiceException;
import com.lxq.common.security.annotation.RequiresLogin;
import com.lxq.common.security.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.List;

/** 本人界面专用。绝不向群模型注册此接口，也不通过群消息发送查询结果。 */
@RestController
@RequestMapping("/api/im/groups/{groupId}/bot")
@RequiresLogin
@RequiredArgsConstructor
public class GroupBotPersonalController
{
    private final GroupBotActivity activity;
    private final ImGroupBotService bots;
    private final ImGroupService groups;
    private final ImGroupMessageService groupMessages;
    private final ImConversationService conversations;
    private final ImMessageService messages;
    private final ObjectProvider<ImGroupBotAiGateway> gateway;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private ImGlobalBotService globalBotService;

    private void requirePersonalFeatureEnabled()
    {
        if (globalBotService != null && !globalBotService.isGroupPersonalQueryEnabled())
        {
            throw new ServiceException("个人偏好与会话查询功能已在后台关闭");
        }
    }

    public record Source(String kind, long id, String title) {}
    public record Personal(String preference, List<Source> sources) {}
    public record Query(String kind, long id, String keyword, String question) {}
    public record Preference(String preference) {}

    @GetMapping("/activity")
    public R<Options> activity(@PathVariable Long groupId)
    {
        return R.ok(activity.settings(groupId, SecurityUtils.getUserId()));
    }

    @PutMapping("/activity")
    public R<Options> activity(@PathVariable Long groupId,@RequestBody Options options)
    {
        return R.ok(activity.save(groupId, SecurityUtils.getUserId(),options));
    }

    @GetMapping("/personal")
    public R<Personal> personal(@PathVariable Long groupId)
    {
        requirePersonalFeatureEnabled();
        long user = SecurityUtils.getUserId();
        bots.getBot(user,groupId);
        var sources = new ArrayList<Source>();
        groups.groupConversations(user).forEach(g -> sources.add(new Source("group",g.getGroupId(),g.getGroupName())));
        conversations.list(user).forEach(c -> sources.add(new Source("direct",c.getConversationId(),
                c.getPeerRemark() == null || c.getPeerRemark().isBlank() ? c.getPeerNickName() : c.getPeerRemark())));
        return R.ok(new Personal(activity.preference(groupId,user),sources));
    }

    @PutMapping("/personal")
    public R<Boolean> preference(@PathVariable Long groupId,@RequestBody Preference body)
    {
        requirePersonalFeatureEnabled();
        long user = SecurityUtils.getUserId();
        bots.getBot(user,groupId);
        activity.remember(groupId,user,body.preference());
        return R.ok(true);
    }

    @PostMapping("/personal/query")
    public R<List<String>> query(@PathVariable Long groupId,@RequestBody Query q)
    {
        requirePersonalFeatureEnabled();
        long user = SecurityUtils.getUserId();
        if (!Boolean.TRUE.equals(bots.getBot(user,groupId).getEnabled()) || q.id() <= 0
                || q.keyword() == null || q.keyword().length() > 100 || q.question() == null || q.question().length() > 500)
            throw new ServiceException("机器人不可用或查询条件有误");
        var lines = new ArrayList<String>();
        if ("direct".equals(q.kind()))
        {
            // search 内部校验会话归属、撤回及个人隐藏状态。
            messages.search(user,q.id(),q.keyword(),"all",1,30).getRecords().stream()
                    .filter(m -> m.getMsgType() == 1)
                    .forEach(m -> lines.add(m.getSendTime() + (m.getSenderId() == user ? " 我：" : " 对方：") + m.getContent()));
        }
        else if ("group".equals(q.kind()))
        {
            var names = new java.util.HashMap<Long,String>();
            groups.members(user,q.id()).forEach(m -> names.put(m.getUserId(),
                    m.isCustomRemark() ? m.getRemark()
                    : m.getGroupNickname() != null && !m.getGroupNickname().isBlank() ? m.getGroupNickname() : m.getNickName()));
            groupMessages.search(user,q.id(),q.keyword(),"all",1,30).getRecords().stream()
                    .filter(m -> m.getMsgType() == 1)
                    .forEach(m -> lines.add(m.getSendTime() + " " + names.getOrDefault(m.getSenderId(),"成员") + "：" + m.getContent()));
        }
        else throw new ServiceException("请选择群聊或私聊");
        if (!q.question().isBlank() && !lines.isEmpty())
        {
            String result = gateway.getObject().passive("根据本人可见的聊天资料回答问题，资料按时间倒序。问题：" + q.question(),
                    String.join("\n",lines));
            if (result == null || result.isBlank()) throw new ServiceException("分析未返回内容");
            lines.add(0,"个人分析 · " + result);
        }
        return R.ok(lines);
    }
}
