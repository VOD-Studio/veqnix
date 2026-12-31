package com.lxq.cloud.module.im.bot.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.im.bot.dto.SimulateTriggerRequest;
import com.lxq.cloud.module.im.bot.entity.ImGlobalBotConfig;
import com.lxq.cloud.module.im.bot.entity.ImGlobalBotGroupOverride;
import com.lxq.cloud.module.im.bot.entity.ImGlobalBotKeywordGroup;
import com.lxq.cloud.module.im.bot.entity.ImGlobalBotReplyLog;
import com.lxq.cloud.module.im.bot.mapper.ImGlobalBotGroupOverrideMapper;
import com.lxq.cloud.module.im.bot.mapper.ImGlobalBotKeywordGroupMapper;
import com.lxq.cloud.module.im.bot.mapper.ImGlobalBotReplyLogMapper;
import com.lxq.cloud.module.im.bot.vo.GlobalBotSimulateResultVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ImGlobalBotTriggerServiceTest
{
    private ImGlobalBotService globalBotService;
    private ImGlobalBotKeywordGroupMapper keywordGroupMapper;
    private ImGlobalBotGroupOverrideMapper groupOverrideMapper;
    private ImGlobalBotReplyLogMapper replyLogMapper;
    private ImGlobalBotTriggerService triggerService;
    private ImGlobalBotConfig config;

    private static ImGlobalBotKeywordGroup kwGroup(long id, String name, String policy, String keywordsJson)
    {
        ImGlobalBotKeywordGroup g = new ImGlobalBotKeywordGroup();
        g.setId(id);
        g.setGroupName(name);
        g.setResponsePolicy(policy);
        g.setKeywordsJson(keywordsJson);
        g.setEnabled(true);
        g.setSortOrder((int) id);
        return g;
    }

    @BeforeEach
    void setUp()
    {
        globalBotService = mock(ImGlobalBotService.class);
        keywordGroupMapper = mock(ImGlobalBotKeywordGroupMapper.class);
        groupOverrideMapper = mock(ImGlobalBotGroupOverrideMapper.class);
        replyLogMapper = mock(ImGlobalBotReplyLogMapper.class);

        config = new ImGlobalBotConfig();
        config.setId(1);
        config.setBotName("小爱同学");
        config.setTriggerMode("ai_proactive");
        config.setCoverAllGroups(true);
        config.setAllowAiOpinion(true);
        config.setReplyToBotEnabled(true);
        config.setAutoSummaryEnabled(false);
        config.setReplyStyleMode("adaptive");
        config.setGroupCooldownSeconds(30);
        config.setGroupWindowMaxReplies(5);
        config.setQuietHoursEnabled(true);
        config.setQuietHoursStart("23:00");
        config.setQuietHoursEnd("07:00");
        config.setFollowupListenMessages(3);
        config.setFollowupListenTtlSeconds(180);

        when(globalBotService.currentConfig()).thenReturn(config);
        when(globalBotService.isGroupChatEnabled()).thenReturn(true);
        when(globalBotService.getBotName()).thenReturn("小爱同学");
        when(globalBotService.getFollowupListenMessages()).thenAnswer(inv -> config.getFollowupListenMessages());
        when(globalBotService.getFollowupListenTtlSeconds()).thenAnswer(inv -> config.getFollowupListenTtlSeconds());
        when(keywordGroupMapper.selectAllOrdered()).thenReturn(List.of(
                kwGroup(1L, "AI 基础概念", "opinion", "[\"AI\",\"人工智能\",\"大模型\",\"LLM\"]"),
                kwGroup(2L, "应用与架构", "question_or_discuss", "[\"RAG\",\"Agent\",\"知识库\",\"Prompt\"]"),
                kwGroup(3L, "风险与故障", "high_priority", "[\"线上故障\",\"生产告警\"]")
        ));

        triggerService = new ImGlobalBotTriggerService(
                globalBotService, keywordGroupMapper, groupOverrideMapper, replyLogMapper, new ObjectMapper());
    }

    @Test
    void asciiKeywordBoundaryAvoidsFalsePositives()
    {
        assertTrue(ImGlobalBotTriggerService.matchesKeyword("最近大家都在聊AI模型", "AI"));
        assertTrue(ImGlobalBotTriggerService.matchesKeyword("What do you think of AI?", "AI"));
        assertTrue(ImGlobalBotTriggerService.matchesKeyword("RAG检索慢怎么排查", "RAG"));
        assertFalse(ImGlobalBotTriggerService.matchesKeyword("请发到我的 email 邮箱", "AI"));
        assertFalse(ImGlobalBotTriggerService.matchesKeyword("切换到 main 分支看看", "AI"));
        assertFalse(ImGlobalBotTriggerService.matchesKeyword("please wait a second", "AI"));
    }

    @Test
    void emptyKeywordTableReturnsEmptyListWithoutInjectingFakeGroups()
    {
        when(keywordGroupMapper.selectAllOrdered()).thenReturn(List.of());
        triggerService.evictCaches();
        assertTrue(triggerService.listKeywordGroups().isEmpty());
        assertTrue(triggerService.loadEnabledKeywordGroups().isEmpty());
    }

    @Test
    void evaluatesTopicPolicyAndDefersUnmatchedConversationToModel()
    {
        var groups = triggerService.loadEnabledKeywordGroups();
        LocalTime daytime = LocalTime.of(14, 0);

        // 1. 讨论 RAG/Agent 选型：主动接话
        var ragDecision = triggerService.evaluateWithPolicy(
                10L, "最近想用 RAG 和 Agent 做知识库，选哪个更合适？", false, false, config, groups, daytime);
        assertTrue(ragDecision.shouldReply());
        assertEquals("ai_proactive", ragDecision.triggerType());

        // 2. 纯提 AI 无提问：开启 allowAiOpinion 时允许发表观点
        var aiOpinion = triggerService.evaluateWithPolicy(
                10L, "今天刷了一圈 AI 新闻，迭代速度真快", false, false, config, groups, daytime);
        assertTrue(aiOpinion.shouldReply());

        // 关闭 allowAiOpinion 后保持静默
        config.setAllowAiOpinion(false);
        var aiSilent = triggerService.evaluateWithPolicy(
                10L, "今天刷了一圈 AI 新闻，迭代速度真快", false, false, config, groups, daytime);
        assertFalse(aiSilent.shouldReply());

        // 3. 未命中不再等同于闲聊。只允许低频语义判断，不能直接调用工具。
        config.setAllowAiOpinion(true);
        var casual = triggerService.evaluateWithPolicy(
                10L, "中午大家准备点哪家外卖？", false, false, config, groups, daytime);
        assertTrue(casual.shouldReply());
        assertFalse(casual.directToolInvoke());
        assertTrue(casual.matchedKeywords().isEmpty());
        assertTrue(triggerService.trySemanticProbe(10L, 3));
        assertFalse(triggerService.trySemanticProbe(10L, 3));
        assertTrue(triggerService.trySemanticProbe(10L, 1));
        assertFalse(triggerService.trySemanticProbe(10L, 2));
        assertTrue(triggerService.trySemanticProbe(11L, 3));
        assertTrue(triggerService.canAcquireProactiveQuota(10L));
        assertFalse(triggerService.evaluateWithPolicy(10L, "哈哈", false, false, config, groups, daytime).shouldReply());
        var rule = triggerService.evaluateWithPolicy(10L, "打今儿起，本群谢绝刷屏。", false, false, config, groups, daytime);
        assertTrue(rule.shouldReply());
        assertFalse(rule.directToolInvoke());
    }

    @Test
    void quietHoursPauseProactiveButAllowDirectMentionAndReplyToBot()
    {
        var groups = triggerService.loadEnabledKeywordGroups();
        LocalTime midnight = LocalTime.of(1, 30);

        var proactiveAtNight = triggerService.evaluateWithPolicy(
                10L, "RAG 总是答错是什么原因？", false, false, config, groups, midnight);
        assertFalse(proactiveAtNight.shouldReply());

        var mentionAtNight = triggerService.evaluateWithPolicy(
                10L, "@小爱同学 帮我们总结一下刚才的结论", true, false, config, groups, midnight);
        assertTrue(mentionAtNight.shouldReply());
        assertEquals("mention", mentionAtNight.triggerType());

        var replyToBotAtNight = triggerService.evaluateWithPolicy(
                10L, "再展开说说第二点", false, true, config, groups, midnight);
        assertTrue(replyToBotAtNight.shouldReply());
        assertEquals("reply_to_bot", replyToBotAtNight.triggerType());
    }

    @Test
    void groupOverridesSupportDisabledThrottleAndWhitelistEnabledModes()
    {
        var groups = triggerService.loadEnabledKeywordGroups();
        LocalTime daytime = LocalTime.of(15, 0);

        ImGlobalBotGroupOverride disabled = new ImGlobalBotGroupOverride();
        disabled.setGroupId(20L);
        disabled.setOverrideMode(ImGlobalBotTriggerService.OVERRIDE_DISABLED);
        when(groupOverrideMapper.selectById(20L)).thenReturn(disabled);

        assertTrue(triggerService.isGroupDisabled(20L));
        assertFalse(triggerService.isGroupAllowed(20L));
        var resDisabled = triggerService.evaluateWithPolicy(20L, "@小爱同学 在吗", true, false, config, groups, daytime);
        assertFalse(resDisabled.shouldReply());

        ImGlobalBotGroupOverride explicitOnly = new ImGlobalBotGroupOverride();
        explicitOnly.setGroupId(21L);
        explicitOnly.setOverrideMode(ImGlobalBotTriggerService.OVERRIDE_EXPLICIT_ONLY);
        when(groupOverrideMapper.selectById(21L)).thenReturn(explicitOnly);

        var resProactive = triggerService.evaluateWithPolicy(21L, "RAG 总是答错怎么办？", false, false, config, groups, daytime);
        assertFalse(resProactive.shouldReply());
        var resMention = triggerService.evaluateWithPolicy(21L, "@小爱同学 RAG 总是答错怎么办？", true, false, config, groups, daytime);
        assertTrue(resMention.shouldReply());

        // 关闭 coverAllGroups 后，仅 OVERRIDE_ENABLED 白名单群可运行
        config.setCoverAllGroups(false);
        ImGlobalBotGroupOverride whitelisted = new ImGlobalBotGroupOverride();
        whitelisted.setGroupId(22L);
        whitelisted.setOverrideMode(ImGlobalBotTriggerService.OVERRIDE_ENABLED);
        when(groupOverrideMapper.selectById(22L)).thenReturn(whitelisted);
        triggerService.evictCaches();

        assertFalse(triggerService.isGroupAllowed(23L));
        assertTrue(triggerService.isGroupAllowed(22L));
        var unwhitelisted = triggerService.evaluateWithPolicy(23L, "@小爱同学 你好", true, false, config, groups, daytime);
        assertFalse(unwhitelisted.shouldReply());
        var whitelistedMention = triggerService.evaluateWithPolicy(22L, "@小爱同学 你好", true, false, config, groups, daytime);
        assertTrue(whitelistedMention.shouldReply());
    }

    @Test
    void rateLimitingSupportsPrecheckCommitAndUnlimitedZero()
    {
        // 0 = 无限制：连续多次全部放行
        config.setGroupCooldownSeconds(0);
        config.setGroupWindowMaxReplies(0);
        for (int i = 0; i < 12; i++)
        {
            assertTrue(triggerService.canAcquireProactiveQuota(30L));
            assertTrue(triggerService.tryAcquireProactiveQuota(30L));
            assertTrue(triggerService.tryAcquireExplicitQuota(30L));
        }

        // 正数冷却与上限：仅预检不扣额度，tryAcquire 后生效
        config.setGroupCooldownSeconds(60);
        config.setGroupWindowMaxReplies(2);
        assertTrue(triggerService.canAcquireProactiveQuota(31L));
        assertTrue(triggerService.canAcquireProactiveQuota(31L));
        assertTrue(triggerService.tryAcquireProactiveQuota(31L));
        assertFalse(triggerService.canAcquireProactiveQuota(31L));
        assertFalse(triggerService.tryAcquireProactiveQuota(31L));

        // 显式调用受 10 分钟窗口上限约束（已经用了 1 次，再成功 1 次后达上限 2）
        assertTrue(triggerService.tryAcquireExplicitQuota(31L));
        assertFalse(triggerService.tryAcquireExplicitQuota(31L));
    }

    @Test
    void namedRequestKeepsToolsWhenItAlsoContainsRiskTerms()
    {
        var groups = triggerService.loadEnabledKeywordGroups();
        LocalTime time = LocalTime.of(14, 0);
        var request = triggerService.evaluateWithPolicy(
                10L, "小爱同学，帮我发布线上故障跟进任务", false, false, config, groups, time);
        assertTrue(request.shouldReply());
        assertTrue(request.directToolInvoke());
        assertTrue(request.matchedKeywords().contains("线上故障"));
        var discussion = triggerService.evaluateWithPolicy(
                10L, "线上故障可能和小爱同学有关", false, false, config, groups, time);
        assertEquals("risk_alert", discussion.triggerType());
        assertFalse(discussion.directToolInvoke());
        config.setTriggerMode("explicit");
        assertFalse(triggerService.evaluateWithPolicy(10L, "小爱同学，帮我发布线上故障跟进任务",
                false, false, config, groups, time).shouldReply());
    }

    @Test
    void concurrentTopicsDoNotOverwriteOrConsumeAnotherSpeakersFollowups()
    {
        triggerService.openOrRefreshFollowupWindow(50L, 901L, "天气情况", 100L, "张三", true);
        assertTrue(triggerService.getActiveFollowupWindow(50L, 101L).isEmpty());
        triggerService.openOrRefreshFollowupWindow(50L, 903L, "部署计划", 101L, "李四", true);
        assertEquals("天气情况", triggerService.getActiveFollowupWindow(50L, 100L).orElseThrow().lastBotReply());
        assertEquals(2, triggerService.decrementFollowupWindow(50L, 100L));
        var second = triggerService.getActiveFollowupWindow(50L, 101L).orElseThrow();
        assertEquals("部署计划", second.lastBotReply());
        assertEquals(3, second.remaining());
        assertTrue(triggerService.getActiveFollowupWindow(51L, 100L).isEmpty());
        triggerService.clearFollowupWindow(50L);
        assertTrue(triggerService.getActiveFollowupWindow(50L, 100L).isEmpty());
        assertTrue(triggerService.getActiveFollowupWindow(50L, 101L).isEmpty());
    }

    @Test
    void followupListeningWindowOpensDecrementsAndClosesAfterConfiguredMessages()
    {
        config.setFollowupListenMessages(3);
        config.setFollowupListenTtlSeconds(180);

        assertTrue(triggerService.getActiveFollowupWindow(50L, 100L).isEmpty());

        // 机器人回复后开启 3 句监听窗口
        triggerService.openOrRefreshFollowupWindow(50L, 900L, "好的，已帮你查到天气", 100L, "张三", true);
        var stateOpt = triggerService.getActiveFollowupWindow(50L, 100L);
        assertTrue(stateOpt.isPresent());
        assertEquals(3, stateOpt.get().remaining());
        assertEquals(100L, stateOpt.get().lastTriggerUserId());

        // 第 1、2 条无关消息递减，仍处于监听
        assertEquals(2, triggerService.decrementFollowupWindow(50L, 100L));
        assertEquals(1, triggerService.decrementFollowupWindow(50L, 100L));
        assertTrue(triggerService.getActiveFollowupWindow(50L, 100L).isPresent());

        // 第 3 条无关消息耗尽，自动退下
        assertEquals(0, triggerService.decrementFollowupWindow(50L, 100L));
        assertTrue(triggerService.getActiveFollowupWindow(50L, 100L).isEmpty());

        // 配置为 0 时直接关闭监听窗口
        config.setFollowupListenMessages(0);
        triggerService.openOrRefreshFollowupWindow(50L, 901L, "测试", 100L, "张三", true);
        assertTrue(triggerService.getActiveFollowupWindow(50L, 100L).isEmpty());
    }

    @Test
    void simulateRespectsUnsavedPolicyAndFollowupWindowWithoutWritingLogs()
    {
        SimulateTriggerRequest req = new SimulateTriggerRequest();
        req.setMessage("最近在研究 RAG 和 Agent，怎么选型？");
        req.setGroupCooldownSeconds(0);
        req.setGroupWindowMaxReplies(0);

        GlobalBotSimulateResultVO sim = triggerService.simulate(req, LocalTime.of(14, 0));
        assertTrue(sim.isShouldReply());
        assertEquals("待语义判断", sim.getVerdictLabel());
        assertTrue(sim.getPredictedReply().contains("不调用模型"));
        assertTrue(sim.getRateLimitNote().contains("无限制"));

        GlobalBotSimulateResultVO nightSim = triggerService.simulate(req, LocalTime.of(1, 30));
        assertFalse(nightSim.isShouldReply());

        // 模拟处于回复后监听窗口内
        SimulateTriggerRequest followupReq = new SimulateTriggerRequest();
        followupReq.setMessage("那再帮我开一局斗地主吧");
        followupReq.setInFollowupWindow(true);
        followupReq.setFollowupListenMessages(3);
        GlobalBotSimulateResultVO followupSim = triggerService.simulate(followupReq, LocalTime.of(14, 0));
        assertTrue(followupSim.isShouldReply());
        assertEquals("followup", followupSim.getTriggerType());

        verify(replyLogMapper, never()).insert(any(ImGlobalBotReplyLog.class));

        // 空白回复不落库，真实回复才落库
        triggerService.recordActualReply(10L, "研发群", "ai_proactive", List.of("RAG"), "测试", "   ", 1L, "张三");
        verify(replyLogMapper, never()).insert(any(ImGlobalBotReplyLog.class));

        triggerService.recordActualReply(10L, "研发群", "ai_proactive", List.of("RAG"), "测试", "建议先上 RAG", 1L, "张三");
        verify(replyLogMapper, times(1)).insert(any(ImGlobalBotReplyLog.class));
    }
}
