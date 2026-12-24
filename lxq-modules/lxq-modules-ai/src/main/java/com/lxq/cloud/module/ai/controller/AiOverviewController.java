package com.lxq.cloud.module.ai.controller;

import com.lxq.cloud.module.ai.dto.AgentActionView;
import com.lxq.cloud.module.ai.entity.AiGenerationJob;
import com.lxq.cloud.module.ai.mapper.AiGenerationJobMapper;
import com.lxq.cloud.module.ai.service.AiAgentActionService;
import com.lxq.cloud.module.ai.service.AiMessageService;
import com.lxq.cloud.module.ai.service.AiSessionService;
import com.lxq.cloud.module.ai.service.AiUserStatService;
import com.lxq.common.core.domain.R;
import com.lxq.common.core.web.controller.BaseController;
import com.lxq.common.core.web.page.TableDataInfo;
import com.lxq.common.security.annotation.RequiresPermissions;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * AI 用户调用总览（管理端）
 *
 * @author lxq
 */
@RestController
@RequestMapping("/overview")
public class AiOverviewController extends BaseController
{
    private final AiUserStatService userStatService;
    private final AiSessionService sessionService;
    private final AiMessageService messageService;
    private final AiAgentActionService agentActionService;
    private final AiGenerationJobMapper generations;

    public AiOverviewController(AiUserStatService userStatService, AiSessionService sessionService,
                                AiMessageService messageService, AiAgentActionService agentActionService,
                                AiGenerationJobMapper generations)
    {
        this.userStatService = userStatService;
        this.sessionService = sessionService;
        this.messageService = messageService;
        this.agentActionService = agentActionService;
        this.generations = generations;
    }

    /**
     * 用户卡片分页（平台全量用户，支持 userName 模糊搜索）
     */
    @RequiresPermissions("ai:overview:list")
    @GetMapping("/list")
    public TableDataInfo list(@RequestParam(value = "userName", required = false) String userName,
                              @RequestParam(value = "userId", required = false) Long userId,
                              @RequestParam(value = "pageNum", defaultValue = "1") int pageNum,
                              @RequestParam(value = "pageSize", defaultValue = "20") int pageSize)
    {
        TableDataInfo table = new TableDataInfo();
        table.setRows(userStatService.overviewList(userName, pageNum, pageSize));
        table.setTotal(userStatService.overviewTotal(userName));
        return table;
    }

    /**
     * 某用户的会话列表
     */
    @RequiresPermissions("ai:overview:list")
    @GetMapping("/sessions/{userId}")
    public R sessions(@PathVariable("userId") Long userId)
    {
        return R.ok(sessionService.listForOverview(userId));
    }

    /**
     * 某会话的消息列表
     */
    @RequiresPermissions("ai:overview:list")
    @GetMapping("/messages/{sessionId}")
    public R messages(@PathVariable("sessionId") Long sessionId)
    {
        return R.ok(messageService.listForOverview(sessionId));
    }

    /**
     * 某会话内全部 Agent 操作（含已执行/取消/超时/失败终态），总览回放确认卡片用（只读）
     */
    @RequiresPermissions("ai:overview:list")
    @GetMapping("/actions/{sessionId}")
    public R<List<AgentActionView>> actions(@PathVariable("sessionId") Long sessionId)
    {
        List<AgentActionView> actions = agentActionService.listSessionViewsForSession(sessionId);
        if (!actions.isEmpty())
        {
            Map<String, Long> messages = new HashMap<>();
            for (AiGenerationJob job : generations.bySession(sessionId))
            {
                if (job.getActionToken() != null) messages.putIfAbsent(job.getActionToken(), job.getMessageId());
            }
            actions.forEach(action -> action.setMessageId(messages.get(action.getActionToken())));
        }
        return R.ok(actions);
    }
}
