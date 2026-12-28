package com.lxq.cloud.module.im.bot.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.im.bot.dto.SimulateTriggerRequest;
import com.lxq.cloud.module.im.bot.entity.ImGlobalBotConfig;
import com.lxq.cloud.module.im.bot.entity.ImGlobalBotGroupOverride;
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

        when(globalBotService.currentConfig()).thenReturn(config);
        when(globalBotService.isGroupChatEnabled()).thenReturn(true);
        when(globalBotService.getBotName()).thenReturn("小爱同学");
        when(keywordGroupMapper.selectAllOrdered()).thenReturn(List.of());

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
    void evaluatesAiTopicOpinionAndSilentCasualChatCorrectly()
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

        // 3. 普通日常闲聊：始终静默
        config.setAllowAiOpinion(true);
        var casual = triggerService.evaluateWithPolicy(
                10L, "中午大家准备点哪家外卖？", false, false, config, groups, daytime);
        assertFalse(casual.shouldReply());
        assertEquals("silent", casual.triggerType());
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
    void groupOverridesDisableOrDowngradeSpecificGroup()
    {
        var groups = triggerService.loadEnabledKeywordGroups();
        LocalTime daytime = LocalTime.of(15, 0);

        ImGlobalBotGroupOverride disabled = new ImGlobalBotGroupOverride();
        disabled.setGroupId(20L);
        disabled.setOverrideMode(ImGlobalBotTriggerService.OVERRIDE_DISABLED);
        when(groupOverrideMapper.selectById(20L)).thenReturn(disabled);

        assertTrue(triggerService.isGroupDisabled(20L));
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
    }

    @Test
    void rateLimitingSupportsUnlimitedZeroAndEnforcesPositiveLimits()
    {
        // 0 = 无限制：连续多次全部放行
        config.setGroupCooldownSeconds(0);
        config.setGroupWindowMaxReplies(0);
        for (int i = 0; i < 12; i++)
        {
            assertTrue(triggerService.tryAcquireProactiveQuota(30L));
            assertTrue(triggerService.tryAcquireExplicitQuota(30L));
        }

        // 正数冷却与上限：第 1 次通过，冷却期内第 2 次拦截
        config.setGroupCooldownSeconds(60);
        config.setGroupWindowMaxReplies(2);
        assertTrue(triggerService.tryAcquireProactiveQuota(31L));
        assertFalse(triggerService.tryAcquireProactiveQuota(31L));

        // 显式调用受 10 分钟窗口上限约束
        assertTrue(triggerService.tryAcquireExplicitQuota(31L));
        assertFalse(triggerService.tryAcquireExplicitQuota(31L));
    }

    @Test
    void simulateNeverWritesLogsAndRecordActualReplyOnlyWritesNonBlankReplies()
    {
        SimulateTriggerRequest req = new SimulateTriggerRequest();
        req.setMessage("最近在研究 RAG 和 Agent，怎么选型？");
        req.setGroupCooldownSeconds(0);
        req.setGroupWindowMaxReplies(0);

        GlobalBotSimulateResultVO sim = triggerService.simulate(req, LocalTime.of(14, 0));
        assertTrue(sim.isShouldReply());
        assertFalse(sim.getPredictedReply().isBlank());
        assertTrue(sim.getRateLimitNote().contains("无限制"));

        GlobalBotSimulateResultVO nightSim = triggerService.simulate(req, LocalTime.of(1, 30));
        assertFalse(nightSim.isShouldReply());
        verify(replyLogMapper, never()).insert(any(ImGlobalBotReplyLog.class));

        // 空白回复不落库，真实回复才落库
        triggerService.recordActualReply(10L, "研发群", "ai_proactive", List.of("RAG"), "测试", "   ", 1L, "张三");
        verify(replyLogMapper, never()).insert(any(ImGlobalBotReplyLog.class));

        triggerService.recordActualReply(10L, "研发群", "ai_proactive", List.of("RAG"), "测试", "建议先上 RAG", 1L, "张三");
        verify(replyLogMapper, times(1)).insert(any(ImGlobalBotReplyLog.class));
    }
}
