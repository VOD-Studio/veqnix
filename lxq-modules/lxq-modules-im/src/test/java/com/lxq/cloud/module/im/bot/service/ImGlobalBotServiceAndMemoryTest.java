package com.lxq.cloud.module.im.bot.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.im.attachment.ImGroupBotAttachmentReader;
import com.lxq.cloud.module.im.bot.dto.UpdateBotUserProfileRequest;
import com.lxq.cloud.module.im.bot.dto.UpdateGlobalBotConfigRequest;
import com.lxq.cloud.module.im.bot.entity.ImGlobalBotConfig;
import com.lxq.cloud.module.im.bot.entity.ImGlobalBotUserProfile;
import com.lxq.cloud.module.im.bot.mapper.ImGlobalBotConfigMapper;
import com.lxq.cloud.module.im.bot.mapper.ImGlobalBotUserProfileMapper;
import com.lxq.cloud.module.im.bot.vo.GlobalBotUserProfileVO;
import com.lxq.cloud.module.im.group.bot.ImGroupBotAiGateway;
import com.lxq.cloud.module.im.mapper.ImConversationMapper;
import com.lxq.cloud.module.im.mapper.ImUserMapper;
import com.lxq.cloud.module.im.service.ImMessageContentValidator;
import com.lxq.cloud.module.im.service.ImMessageService;
import com.lxq.cloud.module.im.vo.ImHistoryWindow;
import com.lxq.cloud.module.im.vo.ImMessageVO;
import com.lxq.cloud.module.im.vo.ImUserVO;
import com.lxq.common.core.config.SiteIntegrationConfigProvider;
import com.lxq.common.core.config.SiteIntegrationKeys;
import com.lxq.common.core.event.UserProfileChangedEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Executor;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ImGlobalBotServiceAndMemoryTest
{
    private ImGlobalBotConfigMapper configMapper;
    private ImGlobalBotUserProfileMapper profileMapper;
    private ImConversationMapper conversationMapper;
    private ImUserMapper userMapper;
    private ImMessageService messageService;
    private ImGroupBotAttachmentReader attachmentReader;
    private ApplicationEventPublisher eventPublisher;
    private ImGroupBotAiGateway aiGateway;
    private Map<String, Boolean> featureMap;

    private ImGlobalBotService globalBotService;
    private ImGlobalBotMemoryService memoryService;
    private ImDirectBotResponder directBotResponder;

    @BeforeEach
    void setUp()
    {
        configMapper = mock(ImGlobalBotConfigMapper.class);
        profileMapper = mock(ImGlobalBotUserProfileMapper.class);
        conversationMapper = mock(ImConversationMapper.class);
        userMapper = mock(ImUserMapper.class);
        messageService = mock(ImMessageService.class);
        attachmentReader = mock(ImGroupBotAttachmentReader.class);
        eventPublisher = mock(ApplicationEventPublisher.class);
        aiGateway = mock(ImGroupBotAiGateway.class);

        featureMap = new HashMap<>();
        SiteIntegrationConfigProvider integrationProvider = new SiteIntegrationConfigProvider()
        {
            @Override
            public Optional<String> get(String key)
            {
                Boolean v = featureMap.get(key);
                return v == null ? Optional.empty() : Optional.of(String.valueOf(v));
            }

            @Override
            public boolean getBoolean(String key, boolean defaultValue)
            {
                return featureMap.getOrDefault(key, defaultValue);
            }
        };

        ImGlobalBotConfig defaultRow = new ImGlobalBotConfig();
        defaultRow.setId(1);
        defaultRow.setBotUserId(999L);
        defaultRow.setBotName("云小助");
        defaultRow.setBotAvatar("");
        defaultRow.setSignature("全站 AI 伙伴");
        defaultRow.setPersonaPrompt("你是全站好友");
        defaultRow.setPersonality("机智幽默");
        defaultRow.setSpeakingStyleDefault("自然口语");
        defaultRow.setMirrorIntensity("high");
        defaultRow.setMirrorInstruction("以彼之道还施彼身");
        defaultRow.setWelcomeMessage("你好呀，我是云小助！");
        defaultRow.setMemoryAutoLearn(true);
        defaultRow.setMemoryLearnInterval(2);

        when(configMapper.selectById(1)).thenReturn(defaultRow);

        globalBotService = new ImGlobalBotService(configMapper, profileMapper, conversationMapper, eventPublisher);
        ReflectionTestUtils.setField(globalBotService, "integrationConfig", integrationProvider);
        ReflectionTestUtils.setField(globalBotService, "messageService", messageService);

        memoryService = new ImGlobalBotMemoryService(profileMapper, globalBotService, userMapper, new ObjectMapper());
        ReflectionTestUtils.setField(memoryService, "aiGateway", aiGateway);
        ReflectionTestUtils.setField(memoryService, "aiChatExecutor", (Executor) Runnable::run);

        directBotResponder = new ImDirectBotResponder(
                globalBotService, memoryService, messageService, userMapper, attachmentReader, new ObjectMapper());
        ReflectionTestUtils.setField(directBotResponder, "aiGateway", aiGateway);
        ReflectionTestUtils.setField(directBotResponder, "aiChatExecutor", (Executor) Runnable::run);
    }

    @Test
    void masterSwitchGatesAllGlobalAndGroupBotFeatures()
    {
        assertTrue(globalBotService.isGlobalBotEnabled());
        assertTrue(globalBotService.isPrivateChatEnabled());
        assertTrue(globalBotService.isGroupChatEnabled());
        assertTrue(globalBotService.isStyleMemoryEnabled());
        assertTrue(globalBotService.isStyleMirrorEnabled());
        assertTrue(globalBotService.isGroupCollabEnabled());

        featureMap.put(SiteIntegrationKeys.FEATURE_GLOBAL_BOT_STYLE_MIRROR_ENABLED, false);
        assertFalse(globalBotService.isStyleMirrorEnabled());
        assertTrue(globalBotService.isPrivateChatEnabled());

        featureMap.put(SiteIntegrationKeys.FEATURE_GLOBAL_BOT_ENABLED, false);
        assertFalse(globalBotService.isPrivateChatEnabled());
        assertFalse(globalBotService.isGroupChatEnabled());
        assertFalse(globalBotService.isAutoFriendEnabled());
        assertFalse(globalBotService.isGroupActivityEnabled());
        assertFalse(globalBotService.isGroupGameEnabled());
    }

    @Test
    void updateConfigSyncsSysUserAndPublishesProfileEvent()
    {
        UpdateGlobalBotConfigRequest req = new UpdateGlobalBotConfigRequest();
        req.setBotName("小墨");
        req.setSignature("你的损友搭子");
        req.setPersonality("毒舌又靠谱");
        req.setMirrorIntensity("medium");

        globalBotService.updateConfig(1L, req);

        verify(configMapper).updateById(any(ImGlobalBotConfig.class));
        verify(configMapper).syncBotSysUser(999L, "小墨", "", "你的损友搭子");
        verify(eventPublisher).publishEvent(any(UserProfileChangedEvent.class));
    }

    @Test
    void ensureDefaultConversationCreatesOnceAndSendsWelcome()
    {
        when(conversationMapper.selectIdByUsers(100L, 999L)).thenReturn(null);

        globalBotService.ensureDefaultConversation(100L);

        verify(conversationMapper).insertOrGetId(any());
        verify(messageService).sendSystemMessage(eq(999L), eq(100L),
                eq(ImMessageContentValidator.TEXT_MESSAGE_TYPE), eq("你好呀，我是云小助！"), eq("gbot-welcome-100"));

        // 已有会话时不重复创建
        reset(conversationMapper, messageService);
        when(conversationMapper.selectIdByUsers(100L, 999L)).thenReturn(55L);
        globalBotService.ensureDefaultConversation(100L);
        verify(conversationMapper, never()).insertOrGetId(any());
        verify(messageService, never()).sendSystemMessage(any(), any(), anyInt(), any(), any());
    }

    @Test
    void styleMemoryLearnsHeuristicImmediatelyAndTriggersAiAndMirrorsUserStyle()
    {
        Map<Long, ImGlobalBotUserProfile> store = new HashMap<>();
        when(profileMapper.selectById(anyLong())).thenAnswer(inv -> store.get(inv.getArgument(0)));
        when(profileMapper.insert(any(ImGlobalBotUserProfile.class))).thenAnswer(inv -> {
            ImGlobalBotUserProfile p = inv.getArgument(0);
            store.put(p.getUserId(), p);
            return 1;
        });
        when(profileMapper.updateById(any(ImGlobalBotUserProfile.class))).thenAnswer(inv -> {
            ImGlobalBotUserProfile p = inv.getArgument(0);
            store.put(p.getUserId(), p);
            return 1;
        });

        ImUserVO u = new ImUserVO();
        u.setUserId(42L);
        u.setUserName("zhangsan");
        u.setNickName("张三");
        when(userMapper.selectAvailableUserById(42L)).thenReturn(u);

        when(aiGateway.analyzeUserStyle(eq("张三"), anyString(), anyString(), anyString(), anyList(), anyList()))
                .thenReturn(new ImGroupBotAiGateway.StyleAnalysis(
                        "外向幽默、直爽爱玩梗",
                        "自然口语吐槽，爱用哈哈和波浪号~",
                        "幽默吐槽,波浪号",
                        "用轻松口语接梗，适当带哈哈和~"));

        // 第1条发言：立刻生成启发式风格（且默认排除 short_reply，不学习极短句）
        memoryService.recordUserUtterance(42L, "哈哈哈笑死我了~");
        ImGlobalBotUserProfile p1 = store.get(42L);
        assertNotNull(p1);
        assertFalse(p1.getSpeakingStyle().isBlank());
        assertFalse(p1.getSpeakingStyle().contains("极短句"));
        assertFalse(p1.getManualLocked());
        assertEquals(1, p1.getMessageCount());

        // 第2条发言：触发 AI 深度画像分析（并传入全局排除学习约束）
        memoryService.recordUserUtterance(42L, "快帮我看看今天啥天气呀！");
        ImGlobalBotUserProfile p2 = store.get(42L);
        assertEquals("外向幽默、直爽爱玩梗", p2.getPersonalitySummary());
        assertEquals("自然口语吐槽，爱用哈哈和波浪号~", p2.getSpeakingStyle());
        assertEquals(0, p2.getPendingSamples());

        // 验证拼装「以彼之道还施彼身」提示词包含核心性格、用户风格以及排除学习约束
        String prompt = memoryService.buildPersonaAndStylePrompt(42L, "张三");
        assertTrue(prompt.contains("以彼之道，还施彼身"));
        assertTrue(prompt.contains("外向幽默、直爽爱玩梗"));
        assertTrue(prompt.contains("自然口语吐槽，爱用哈哈和波浪号~"));
        assertTrue(prompt.contains("禁止模仿"));
        assertTrue(prompt.contains("说话过短"));
        String groupPrompt = memoryService.buildGroupPersonaPrompt();
        assertTrue(groupPrompt.contains("全站好友"));
        assertFalse(groupPrompt.contains("外向幽默"));
        assertFalse(groupPrompt.contains("笑死我了"));
        assertFalse(groupPrompt.contains("轻松口语接梗"));
        memoryService.recordUserUtterance(42L, "快帮我看看今天啥天气呀！");
        memoryService.recordUserUtterance(42L, "我的验证码是 165432");
        memoryService.recordUserUtterance(42L, "记住我的项目代号是小熊");
        assertEquals(2, store.get(42L).getMessageCount());

        // 后台人工修改并锁定后，后续发言不会覆盖人工设定
        UpdateBotUserProfileRequest edit = new UpdateBotUserProfileRequest();
        edit.setPersonalitySummary("沉稳严谨");
        edit.setSpeakingStyle("书面化、极简");
        edit.setManualLocked(true);
        GlobalBotUserProfileVO detail = new GlobalBotUserProfileVO();
        detail.setUserId(42L);
        detail.setPersonalitySummary("沉稳严谨");
        when(profileMapper.selectProfileDetail(42L)).thenReturn(detail);
        memoryService.saveProfile(1L, 42L, edit);
        assertTrue(Boolean.TRUE.equals(store.get(42L).getManualLocked()));

        memoryService.recordUserUtterance(42L, "再来一条哈哈哈");
        memoryService.recordUserUtterance(42L, "再来一条笑死了");
        assertEquals("沉稳严谨", store.get(42L).getPersonalitySummary());
    }

    @Test
    void groupMemoryIsolatesGroupsAndEnforcesRoleForRules()
    {
        var groupMemoryMapper = mock(com.lxq.cloud.module.im.bot.mapper.ImGlobalBotGroupMemoryMapper.class);
        Map<Long, com.lxq.cloud.module.im.bot.entity.ImGlobalBotGroupMemory> memStore = new HashMap<>();
        when(groupMemoryMapper.selectById(anyLong())).thenAnswer(inv -> memStore.get(inv.getArgument(0)));
        when(groupMemoryMapper.insert(any(com.lxq.cloud.module.im.bot.entity.ImGlobalBotGroupMemory.class))).thenAnswer(inv -> {
            com.lxq.cloud.module.im.bot.entity.ImGlobalBotGroupMemory m = inv.getArgument(0);
            memStore.put(m.getGroupId(), m);
            return 1;
        });
        when(groupMemoryMapper.updateById(any(com.lxq.cloud.module.im.bot.entity.ImGlobalBotGroupMemory.class))).thenAnswer(inv -> {
            com.lxq.cloud.module.im.bot.entity.ImGlobalBotGroupMemory m = inv.getArgument(0);
            memStore.put(m.getGroupId(), m);
            return 1;
        });

        var groupMapper = mock(com.lxq.cloud.module.im.group.mapper.ImGroupMapper.class);
        when(groupMapper.lockGroup(101L)).thenReturn(101L);
        when(groupMemoryMapper.audience(101L)).thenReturn("local");
        when(groupMemoryMapper.activeRole(101L, 1L)).thenReturn(1);
        when(groupMemoryMapper.activeRole(101L, 10L)).thenReturn(3);
        when(groupMemoryMapper.visibleSources(eq(101L), anyCollection(), eq(false), nullable(Long.class)))
                .thenReturn(List.of(31L, 32L, 33L));
        ImGlobalBotGroupMemoryService groupMemoryService =
                new ImGlobalBotGroupMemoryService(groupMemoryMapper, globalBotService, groupMapper, new ObjectMapper());
        ReflectionTestUtils.setField(groupMemoryService, "aiGateway", aiGateway);
        ReflectionTestUtils.setField(groupMemoryService, "aiChatExecutor", (Executor) Runnable::run);

        // 普通成员（role=3）不能写入群规，只能记关键信息
        String denied = groupMemoryService.rememberFromConversation(101L, 10L, 3, "rules", "add", "晚上十点后不发广告", 31L);
        assertTrue(denied.contains("群主或群管理员"));
        assertNull(memStore.get(101L));

        // 群主（role=1）写入群规成功
        String ruleOk = groupMemoryService.rememberFromConversation(101L, 1L, 1, "rules", "add", "群里禁止发外部广告链接", 32L);
        assertTrue(ruleOk.contains("记住了"));

        // 普通成员记录关键信息成功，且群之间完全隔离
        String factOk = groupMemoryService.rememberFromConversation(101L, 10L, 3, "facts", "add", "每周五下午 5 点统一发版", 33L);
        assertTrue(factOk.contains("记住了"));

        String prompt101 = groupMemoryService.buildGroupMemoryPrompt(101L, "研发测试群");
        assertTrue(prompt101.contains("群里禁止发外部广告链接"));
        assertTrue(prompt101.contains("每周五下午 5 点统一发版"));
        assertEquals("", groupMemoryService.buildGroupMemoryPrompt(102L, "另一个群"));
    }

    @Test
    void directBotResponderRepliesToHumanPrivateMessage()
    {
        ImUserVO u = new ImUserVO();
        u.setUserId(77L);
        u.setNickName("小明");
        when(userMapper.selectAvailableUserById(77L)).thenReturn(u);
        when(messageService.historyWindow(eq(77L), eq(500L), anyInt(), eq("before"), eq(888L)))
                .thenReturn(new ImHistoryWindow<>(List.of(), false, false));
        when(aiGateway.generateDirectReply(any(), any())).thenReturn("收到啦，这就帮你安排！");

        ImMessageVO incoming = new ImMessageVO();
        incoming.setMsgId(888L);
        incoming.setConversationId(500L);
        incoming.setSenderId(77L);
        incoming.setReceiverId(999L);
        incoming.setMsgType(ImMessageContentValidator.TEXT_MESSAGE_TYPE);
        incoming.setContent("今天吃点啥好呢~");

        directBotResponder.handleDirectInvocation(incoming, 999L);

        ArgumentCaptor<ImGroupBotAiGateway.DirectBotRequest> reqCap =
                ArgumentCaptor.forClass(ImGroupBotAiGateway.DirectBotRequest.class);
        verify(aiGateway).generateDirectReply(reqCap.capture(), any());
        assertEquals("今天吃点啥好呢~", reqCap.getValue().userPrompt());
        assertEquals("小明", reqCap.getValue().triggerUserName());
        assertTrue(reqCap.getValue().personaAndStylePrompt().contains("以彼之道，还施彼身"));

        verify(messageService).sendSystemMessage(eq(999L), eq(77L),
                eq(ImMessageContentValidator.TEXT_MESSAGE_TYPE),
                eq("收到啦，这就帮你安排！"),
                eq("gbot-dm-888"));
    }
}
