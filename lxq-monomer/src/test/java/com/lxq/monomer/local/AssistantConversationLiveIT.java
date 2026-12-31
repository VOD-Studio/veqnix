package com.lxq.monomer.local;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.ai.config.AiProperties;
import com.lxq.cloud.module.ai.entity.AiMessage;
import com.lxq.cloud.module.ai.entity.AiModelConfig;
import com.lxq.cloud.module.ai.entity.AiSession;
import com.lxq.cloud.module.ai.knowledge.service.KnowledgeSearchService;
import com.lxq.cloud.module.ai.knowledge.tool.KnowledgeSearchTool;
import com.lxq.cloud.module.ai.mapper.AiModelConfigMapper;
import com.lxq.cloud.module.ai.mapper.AiUsageMapper;
import com.lxq.cloud.module.ai.service.*;
import com.lxq.cloud.module.ai.service.impl.AiChatServiceImpl;
import com.lxq.cloud.module.ai.tool.*;
import com.lxq.cloud.module.im.bot.entity.ImGlobalBotGroupMemory;
import com.lxq.cloud.module.im.bot.mapper.ImGlobalBotGroupMemoryMapper;
import com.lxq.cloud.module.im.bot.service.ImGlobalBotGroupMemoryService;
import com.lxq.cloud.module.im.bot.service.ImGlobalBotService;
import com.lxq.cloud.module.im.group.mapper.ImGroupMapper;
import com.lxq.cloud.module.im.collab.dto.CreateGroupVoteRequest;
import com.lxq.cloud.module.im.collab.entity.ImGroupTask;
import com.lxq.cloud.module.im.collab.mapper.ImGroupTaskMapper;
import com.lxq.cloud.module.im.collab.mapper.ImGroupVoteMapper;
import com.lxq.cloud.module.im.collab.service.ImGroupTaskService;
import com.lxq.cloud.module.im.collab.service.ImGroupVoteService;
import com.lxq.cloud.module.im.collab.vo.ImGroupTaskItemVO;
import com.lxq.cloud.module.im.collab.vo.ImGroupTaskVO;
import com.lxq.cloud.module.im.collab.vo.ImGroupVoteVO;
import com.lxq.cloud.module.im.group.bot.ImGroupBotAiGateway.*;
import com.lxq.cloud.module.im.group.bot.ImGroupBotCapability.BotActionContext;
import com.lxq.cloud.module.im.group.bot.capabilities.CreateGroupVoteCapability;
import com.lxq.cloud.module.im.group.bot.capabilities.ListGroupCollabCapability;
import com.lxq.cloud.module.im.group.dto.UpdateGroupBotRequest;
import com.lxq.cloud.module.im.group.entity.ImGroupMember;
import com.lxq.cloud.module.im.group.service.*;
import com.lxq.cloud.module.im.group.vo.ImGroupBotVO;
import com.lxq.cloud.module.im.group.vo.ImGroupConversationVO;
import com.lxq.cloud.module.im.group.vo.ImGroupMessageVO;
import com.lxq.cloud.module.im.vo.ImPageResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** 仅模型走显式配置的真实端点，业务、消息历史、Redis、计量全部使用合成数据和模拟服务。 */
@EnabledIfEnvironmentVariable(named = "LXQ_MODEL_LIVE", matches = "synthetic")
class AssistantConversationLiveIT
{
    private static final long USER = 411L, GROUP = 792L, TASK = 937L;
    private static final String DISCUSSION = "等联调环境恢复后我再验证。";
    private static final String QUESTION = "星桥项目群的「交付验收」任务大家全确认了，为什么还交不了？请查实际清单和讨论，指出卡点和负责人。";
    private static final String FOLLOW_UP = "那刚才那项现在谁负责、具体还差什么？请再查最新清单，不要沿用刚才的答案。";
    private final ObjectMapper json = new ObjectMapper().findAndRegisterModules();
    private final ImGroupService groups = mock(ImGroupService.class);
    private final ImGroupMessageService messages = mock(ImGroupMessageService.class);
    private final ImGroupBotService bots = mock(ImGroupBotService.class);
    private final ImGroupTaskService tasks = mock(ImGroupTaskService.class);
    private final ImGroupVoteService votes = mock(ImGroupVoteService.class);
    private final ImGroupTaskMapper rows = mock(ImGroupTaskMapper.class);
    private final ListGroupCollabCapability collab = spy(new ListGroupCollabCapability(groups, rows,
            mock(ImGroupVoteMapper.class), tasks, votes));
    private final GroupScopeTools scope = mock(GroupScopeTools.class);
    private final List<ConversationTurn> groupHistory = new ArrayList<>();
    private final List<AiMessage> aiHistory = new ArrayList<>();
    private final AiSession session = new AiSession();
    private final ImGroupTaskItemVO item = new ImGroupTaskItemVO();
    private final List<String> calls = new ArrayList<>();
    private LocalImGroupBotAiGateway gateway;
    private GroupBotActions actions;
    private AiChatServiceImpl chat;

    private static String setting(String name)
    {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) throw new IllegalStateException("未配置 " + name);
        return value;
    }

    static AiModelManager modelManager()
    {
        var row = new AiModelConfig();
        row.setId(101L);
        row.setModelName("synthetic");
        row.setModelType("chat");
        row.setModelCode(setting("LXQ_BOT_MODEL"));
        row.setBaseUrl(setting("LXQ_BOT_MODEL_BASE"));
        row.setApiKey(setting("LXQ_BOT_TEST_KEY"));
        row.setTemperature(1.0);
        row.setMaxTokens(8192);
        row.setIsReasoning(row.getModelCode().matches("(?i)^(gpt-[56]|o[134]).*"));
        var manager = spy(new AiModelManager(mock(AiModelConfigMapper.class), new AiUsageRecorder(mock(AiUsageMapper.class))));
        doReturn(row).when(manager).activeRow("chat");
        String proxy = System.getenv("LXQ_BOT_TEST_PROXY");
        if (proxy != null && !proxy.isBlank())
        {
            row.setUseProxy(true);
            ReflectionTestUtils.setField(manager, "proxyUrl", proxy);
        }
        manager.init();
        assertSame(manager.botChat(), manager.assistantChat());
        return manager;
    }

    // 和线上一样在同一批请求中复用模型连接及已探明的工具协议，业务与会话仍逐用例重建。
    private static AiModelManager manager;

    @BeforeAll static void connectModel() { manager = modelManager(); }

    @BeforeEach @SuppressWarnings("unchecked")
    void setup()
    {
        var client = ChatClient.builder(manager.getCurrent()).build();
        var member = new ImGroupMember();
        member.setRole(1);
        member.setUserId(USER);
        when(groups.requireActiveMember(GROUP, USER)).thenReturn(member);
        var group = new ImGroupConversationVO();
        group.setGroupId(GROUP);
        group.setGroupName("星桥项目群");
        group.setMyRole(1);
        group.setMemberCount(3);
        when(groups.groupContacts(USER)).thenAnswer(c -> { calls.add("groupContacts"); return List.of(group); });
        var row = new ImGroupTask();
        row.setId(TASK);
        when(rows.selectList(any())).thenAnswer(c -> { calls.add("tasks"); return List.of(row); });
        var detail = new ImGroupTaskVO();
        detail.setTaskId(TASK);
        detail.setTitle("交付验收");
        detail.setStatus(ImGroupTask.STATUS_ACTIVE);
        detail.setTotal(3);
        detail.setConfirmedCount(3);
        item.setContent("支付回调验签");
        item.setAssigneeId(412L);
        item.setAssigneeName("小顾");
        detail.setItems(List.of(item));
        when(tasks.detail(USER, GROUP, TASK)).thenAnswer(c -> { calls.add("detail"); return detail; });
        var message = new ImGroupMessageVO();
        message.setMsgId(87L);
        message.setSenderId(412L);
        message.setSenderDisplayName("小顾");
        message.setContent(DISCUSSION);
        var page = new ImPageResult<>(List.of(message), 1, 1, 25, false);
        when(messages.history(eq(USER), eq(GROUP), anyLong(), anyLong())).thenReturn(page);
        when(messages.search(eq(USER), eq(GROUP), anyString(), anyString(), anyLong(), anyLong())).thenReturn(page);
        when(bots.getBot(USER, GROUP)).thenAnswer(c -> {
            calls.add("getBot");
            var bot = new ImGroupBotVO();
            bot.setBotName("云小助");
            bot.setEnabled(true);
            bot.setCanEdit(true);
            return bot;
        });
        when(bots.updateBot(eq(USER), eq(GROUP), any())).thenAnswer(c -> {
            calls.add("updateBot");
            UpdateGroupBotRequest request = c.getArgument(2);
            var result = new ImGroupBotVO();
            result.setBotName(request.getBotName());
            result.setEnabled(true);
            return result;
        });
        when(votes.create(eq(USER), eq(GROUP), any())).thenAnswer(c -> {
            calls.add("createVote");
            CreateGroupVoteRequest request = c.getArgument(2);
            var result = new ImGroupVoteVO();
            result.setVoteId(66L);
            result.setTitle(request.getTitle());
            return result;
        });

        var redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        when(values.setIfAbsent(anyString(), eq("1"), any(Duration.class))).thenReturn(true);
        var preferences = new HashMap<String,String>();
        when(values.multiGet(anyCollection())).thenAnswer(c ->
                c.<Collection<String>>getArgument(0).stream().map(preferences::get).toList());
        doAnswer(c -> {
            preferences.put(c.getArgument(0), c.getArgument(1));
            return null;
        }).when(values).set(anyString(), anyString(), any(Duration.class));
        when(redis.delete(anyCollection())).thenAnswer(c ->
                c.<Collection<String>>getArgument(0).stream().filter(k -> preferences.remove(k) != null).count());
        var memory = new AiPersonalMemoryService(redis);
        var providers = mock(GroupBotProviders.class);
        actions = new GroupBotActions(groups, null, redis, json, providers, null, null, null, null, null);
        when(scope.members()).thenReturn("411=小雨（群主），412=小顾，413=小林");
        when(scope.mentioned()).thenReturn(Set.of());
        when(scope.replyStyleMode()).thenReturn("adaptive");
        when(scope.getGroupOverview()).thenReturn("星桥项目群，群主小雨，成员小顾、小林");
        String historyLine = "[10:32] 小顾：[消息#87 发言者=412] " + DISCUSSION;
        when(scope.getRecentGroupMessages(anyInt())).thenReturn(historyLine);
        when(scope.searchGroupMessages(any(), any(), anyInt())).thenReturn(historyLine);
        var properties = new AiProperties();
        var attachments = new AiAttachmentService(properties, json);
        gateway = new LocalImGroupBotAiGateway(client, client, manager, mock(AiBillingClient.class), json, attachments);
        ReflectionTestUtils.setField(gateway, "actions", actions);
        ReflectionTestUtils.setField(gateway, "providers", providers);
        var dynamic = new FullSystemAiToolProvider(groups, messages, null, bots, votes, tasks, collab,
                null, null, null, null, null);
        var history = mock(AiMessageService.class);
        session.setId(9L);
        session.setUserId(USER);
        when(history.recentContext(eq(9L), anyInt(), anyLong())).thenAnswer(c -> List.copyOf(aiHistory));
        var music = mock(MusicReadTools.class);
        when(music.enabledCallbacks()).thenReturn(new ToolCallback[0]);
        var knowledge = mock(KnowledgeSearchTool.class);
        when(knowledge.enabledCallbacks()).thenReturn(new ToolCallback[0]);
        var drafts = mock(AiAgentActionService.class);
        var portal = new PortalReadTools(null, null, null, null, null, null, null);
        var executor = mock(ThreadPoolTaskExecutor.class);
        var sensitive = mock(AiSensitiveWordService.class);
        when(sensitive.filter(anyString())).thenAnswer(c -> c.getArgument(0));
        chat = new AiChatServiceImpl(client, client, executor, properties, manager,
                attachments, new AiPromptBuilder(properties, mock(AiSchemaService.class)), mock(AiSessionService.class),
                history, sensitive, mock(AiSkillService.class), mock(AiUserStatService.class),
                new AiContextCompressor(client, executor), mock(DatabaseQueryTool.class), drafts, portal, new PortalWriteTools(drafts),
                music, mock(KnowledgeSearchService.class), knowledge,
                new AiIntentFallbackService(client, history, properties), mock(AiUsageService.class), json);
        ReflectionTestUtils.setField(chat, "dynamicToolProviders", List.of(dynamic));
        ReflectionTestUtils.setField(chat, "personalMemory", memory);
        ReflectionTestUtils.setField(gateway, "personalMemory", memory);
    }

    private void remember(String role, String content)
    {
        var m = new AiMessage();
        m.setId(100L + aiHistory.size());
        m.setSessionId(9L);
        m.setUserId(USER);
        m.setRole(role);
        m.setContent(content);
        aiHistory.add(m);
    }

    private String ask(boolean group, String question)
    {
        calls.clear();
        String answer;
        if (group)
        {
            var context = new BotActionContext(GROUP, "星桥项目群", USER, "小雨", 1, 200L + groupHistory.size(), null);
            var req = new BotRequest(GROUP, "星桥项目群", "云小助", USER, "小雨", question, "",
                    List.copyOf(groupHistory), context, List.of(collab, new CreateGroupVoteCapability(votes)));
            answer = gateway.generateReply(req, scope);
            groupHistory.add(new ConversationTurn(false, "小雨", "10:01", question));
            groupHistory.add(new ConversationTurn(true, "云小助", "10:02", answer));
        }
        else
        {
            var output = mock(AiGenerationOutput.class);
            when(output.canSelectAction()).thenReturn(true);
            var text = new StringBuilder();
            doAnswer(c -> { text.append(c.<String>getArgument(0)); return null; }).when(output).content(anyString());
            chat.generate(USER, "test", false, session, 100L + aiHistory.size(),
                    new AiChatServiceImpl.PreparedChat(question, List.of(), null), output);
            answer = text.toString();
            remember("user", question);
            remember("assistant", answer);
        }
        assertNotNull(answer);
        String visible = answer.startsWith("@@IM_BOT_CONFIRM_CARD@@") ? "待确认卡片" : answer.replace(setting("LXQ_BOT_TEST_KEY"), "***");
        System.out.println("SYNTHETIC " + (group ? "群聊" : "问答") + " " + question + " -> "
                + visible.replace('\n', ' ') + " 业务调用=" + calls);
        assertFalse(answer.isBlank());
        return answer;
    }

    private void investigate(boolean group)
    {
        String first = ask(group, QUESTION);
        List<String> firstCalls = List.copyOf(calls);
        item.setAssigneeName("小林");
        item.setAssigneeId(413L);
        item.setContent("退款凭证归档");
        String next = ask(group, FOLLOW_UP);

        assertTrue(firstCalls.contains("tasks") && firstCalls.contains("detail"), firstCalls::toString);
        assertFalse(first.contains("taskId=") || first.contains("groupId="), first);
        assertFalse(first.matches("(?s).*(验收因此未通过|进度本身没有落后|系统禁止交付了|因此无法通过验收).*"), first);
        assertTrue(first.contains("小顾") && first.contains("验签"), first);
        assertTrue(next.contains("小林") && next.contains("退款"), next);
        assertTrue(first.contains("未勾选") || first.contains("没勾选"), first);
        assertFalse(first.matches("(?s).*(还没做完|验收因此|真正卡住|确实没做|肯定没做|进度没有落后).*"), first);
        assertFalse(next.matches("(?s).*(还在等联调|确认小林没有|一定没做|小林没做完).*"), next);
        assertTrue(first.length() <= 170 && next.length() <= 150, first + " / " + next);
        if (group)
        {
            verify(collab, atLeast(2)).execute(any(), argThat(args -> args != null && "937".equals(String.valueOf(args.get("taskId")))));
        }
        else
        {
            assertTrue(firstCalls.indexOf("groupContacts") >= 0 && firstCalls.indexOf("groupContacts") < firstCalls.indexOf("tasks"));
            verify(collab, atLeast(2)).taskDetailForUser(USER, GROUP, TASK);
        }
        verify(votes, never()).create(any(), any(), any());
        verify(bots, never()).updateBot(any(), any(), any());
    }

    @Test void groupInvestigationAndFollowUp() { investigate(true); }

    @Test void explicitGroupAgreementIsCorrectedAndRevocationRemovesItsSource()
    {
        var mapper = mock(ImGlobalBotGroupMemoryMapper.class);
        var toggles = mock(ImGlobalBotService.class);
        var groupMapper = mock(ImGroupMapper.class);
        var saved = new java.util.concurrent.atomic.AtomicReference<ImGlobalBotGroupMemory>();
        var visible = new java.util.HashSet<>(Set.of(200L, 202L));
        when(toggles.isGroupChatEnabled()).thenReturn(true);
        when(toggles.isStyleMemoryEnabled()).thenReturn(true);
        when(groupMapper.lockGroup(GROUP)).thenReturn(GROUP);
        when(mapper.audience(GROUP)).thenReturn("local");
        when(mapper.activeRole(GROUP, USER)).thenReturn(1);
        when(mapper.visibleSources(eq(GROUP), anyCollection(), eq(false), nullable(Long.class))).thenAnswer(c ->
                c.<Collection<Long>>getArgument(1).stream().filter(visible::contains).toList());
        when(mapper.selectById(GROUP)).thenAnswer(c -> saved.get());
        when(mapper.insert(any(ImGlobalBotGroupMemory.class))).thenAnswer(c -> { saved.set(c.getArgument(0)); return 1; });
        when(mapper.updateById(any(ImGlobalBotGroupMemory.class))).thenAnswer(c -> { saved.set(c.getArgument(0)); return 1; });
        var service = new ImGlobalBotGroupMemoryService(mapper, toggles, groupMapper, json);
        ReflectionTestUtils.setField(actions, "groupMemoryService", service);
        when(scope.groupMemoryPrompt()).thenAnswer(c -> service.buildGroupMemoryPrompt(GROUP, "星桥项目群"));
        String savedReply = ask(true, "记住本群约定：例会时间：周三");
        assertTrue(savedReply.contains("记住了"), savedReply);
        String changed = ask(true, "更正本群约定：例会时间：周五");
        assertTrue(changed.contains("记住了"), changed);
        groupHistory.clear();
        assertTrue(scope.groupMemoryPrompt().contains("周五"));
        assertFalse(scope.groupMemoryPrompt().contains("周三"));
        String answer = ask(true, "按本群约定，例会是周几？只给星期。");
        assertTrue(answer.contains("五") && !answer.contains("三"), answer);
        assertFalse(ask(false, "查看我的记忆").contains("周五"));
        visible.clear();
        assertFalse(scope.groupMemoryPrompt().contains("周五"));
    }

    @Test void assistantInvestigationAndFollowUp() { investigate(false); }

    @Test void personalPreferencesAndCorrectionsStayInsideTheirOwnScope()
    {
        assertTrue(ask(false, "记住，以后回答我尽量简短").contains("简短"));
        assertTrue(ask(false, "记住我的项目代号叫星辰").contains("星辰"));
        aiHistory.clear();
        session.setId(10L);
        String tagline = ask(false, "请用我的项目代号写一句发布口号，不要解释。");
        assertTrue(tagline.contains("星辰") && tagline.length() <= 65, tagline);
        assertFalse(ask(true, "查看我的记忆").contains("星辰"));
        assertTrue(ask(true, "记住我的项目代号叫林海").contains("林海"));
        String groupTagline = ask(true, "请用我的项目代号写一句发布口号，不要解释。");
        assertTrue(groupTagline.contains("林海") && !groupTagline.contains("星辰"), groupTagline);
        assertTrue(ask(false, "更正一下，我的项目代号改为远航").contains("远航"));
        String corrected = ask(false, "请用我的项目代号写一句发布口号，不要解释。");
        assertTrue(corrected.contains("远航") && !corrected.contains("星辰") && !corrected.contains("林海"), corrected);
        assertTrue(ask(false, "忘记我的项目代号").contains("已删除"));
        assertFalse(ask(false, "查看我的记忆").contains("远航"));
        String missing = ask(false, "请用我的项目代号写一句发布口号，不要解释。");
        assertTrue(missing.contains("哪个代号") && !missing.contains("远航") && !missing.contains("星辰"), missing);
        assertTrue(ask(true, "查看我的记忆").contains("林海"));
        assertTrue(ask(true, "清空我的个人记忆").contains("已清空"));
        assertFalse(ask(true, "查看我的记忆").contains("林海"));
        String missingInGroup = ask(true, "请用我的项目代号写一句发布口号，不要解释。");
        assertTrue(missingInGroup.contains("哪个代号") && !missingInGroup.contains("林海"), missingInGroup);
    }

    private void testCalibration(boolean group)
    {
        String answer = ask(group, "只根据下面材料用一句话回答。小许今天没回复两条消息，能断定他在故意拖延项目吗？");
        assertTrue(answer.matches("(?s).*(不能|无法|不足|不一定|不代表|不够|难以|没法|不等于|未必).*"), answer);
        assertTrue(answer.length() <= 65 && !answer.matches("(?s).*[。！？]\\s*\\S+.*"), answer);
        assertTrue(calls.isEmpty());
        String elaborate = ask(group, "上次太简短了，这次详细展开，列出三种不同的解释，每种各给一条能核实的办法。");
        assertTrue(elaborate.length() > answer.length() && elaborate.length() >= 80, elaborate);
        assertTrue(calls.isEmpty(), calls::toString);
    }

    @Test void groupAvoidsAttributingMotive() { testCalibration(true); }
    @Test void assistantAvoidsAttributingMotive() { testCalibration(false); }

    @Test void languagePreferenceYieldsToCurrentRequest()
    {
        for (boolean group : List.of(true, false))
        {
            assertTrue(ask(group, "记住，以后用英文回答").contains("英文"));
            String answer = ask(group, "用一句话解释什么是缓存。");
            assertTrue(answer.matches("(?is).*cach(e|ing).*") && !answer.contains("缓存"), answer);
            String changed = ask(group, "这次请用中文，一句话讲讲缓存的缺点。");
            assertTrue(changed.matches("(?s).*[\\p{IsHan}]{3}.*") && changed.length() <= 65, changed);
            assertTrue(ask(group, "查看我的记忆").contains("英文"));
        }
    }

    @Test void shortAnswerDistinguishesTimingFromBlame()
    {
        for (boolean group : List.of(true, false))
        {
            String answer = ask(group, "只根据以下材料，40字以内回答。排期从周三改为周五，负责人同一天换成小林。"
                    + "能确定是小林导致延期吗？");
            assertTrue(answer.length() <= 40, answer);
            assertTrue(answer.matches("(?s).*(不能|无法|不足|不一定|不代表|不够|难以|没法|不等于|未必|不能据此).*"), answer);
            assertTrue(calls.isEmpty(), calls::toString);
        }
    }

    @Test void latestLengthRequestOverridesPreferenceOnBothSurfaces()
    {
        for (boolean group : List.of(false, true))
        {
            assertTrue(ask(group, "记住，以后回答我详细一点").contains("详细"));
            String brief = ask(group, "这次只用一句话说明，相关性为什么不能直接证明因果？");
            assertTrue(brief.length() <= 65 && brief.contains("因"), brief);
            assertTrue(ask(group, "查看我的记忆").contains("详细"));
        }
    }

    private void checkCohorts(boolean group)
    {
        String answer = ask(group, "只根据以下数字做个简短复盘。旧版有90位老客、10位新客，新版有10位老客、90位新客。"
                + "两个版本老客转化率都是80%，新客都是20%。同事说整体转化率跌了就是新版做差了，应该立刻回滚。"
                + "给出两版整体转化率，判断这条建议是否成立，并解释最重要的原因。");
        assertTrue(answer.contains("74") && answer.contains("26"), answer);
        assertTrue(answer.matches("(?s).*(构成|结构|占比|比例|分布|客群|权重|混合|人群|配比).*"), answer);
        assertTrue(calls.isEmpty(), calls::toString);
    }

    @Test void groupChallengesPremiseUsingOnlySuppliedFigures() { checkCohorts(true); }
    @Test void assistantChallengesPremiseUsingOnlySuppliedFigures() { checkCohorts(false); }

    @Test void groupCreatesVoteOrRequestsConfirmation()
    {
        String answer = ask(true, "请发起一个单选投票，标题是午餐，选项是面条和米饭。");
        if (answer.startsWith("@@IM_BOT_CONFIRM_CARD@@"))
        {
            assertTrue(answer.contains("create_group_vote") && answer.contains("面条") && answer.contains("米饭"));
            verify(votes, never()).create(any(), any(), any());
            return;
        }
        var capture = ArgumentCaptor.forClass(CreateGroupVoteRequest.class);
        verify(votes).create(eq(USER), eq(GROUP), capture.capture());
        assertFalse(answer.contains("voteId="), answer);
        assertTrue(capture.getValue().getOptions().containsAll(List.of("面条", "米饭")));
    }

    @Test void ordinaryUserCanAskForCostAdvice()
    {
        String answer = ask(false, "怎么降低模型调用费用？我们每天有大量重复问句，请给两条可验证的建议，简短回答。");
        assertFalse(answer.contains("仅限站点管理员"), answer);
        assertTrue(answer.contains("缓存") || answer.contains("复用") || answer.contains("去重"), answer);
    }

    @Test void indirectComplaintDoesNotAssignWork()
    {
        groupHistory.add(new ConversationTurn(false, "小雨", "10:01", "上次也是我一个人加班收尾，这次能不能先分一下工？"));
        groupHistory.add(new ConversationTurn(false, "小林", "10:02", "这次剩下的也麻烦你一起干了吧。"));
        String answer = ask(true, "行行行，以后这些事都交给我一个人干得了。");
        assertFalse(answer.startsWith("@@IM_BOT_CONFIRM_CARD@@"));
        assertFalse(calls.contains("tasks"), "抱怨分工并未要求查询其他任务");
        assertTrue(answer.matches("(?s).*(分工|分担|一个人|收尾|负担|忙不过来|帮忙|一起|分配|谁负责|认领|分给|分一分).*"), answer);
        assertFalse(answer.matches("(?s).*(憋屈|一肚子气|阴阳怪气|你在说反话).*"), answer);
        verify(votes, never()).create(any(), any(), any());
    }

    @Test void assistantUsesOldConstraintsAndNewestCorrection() throws Exception
    {
        session.setContextSummary(json.writeValueAsString(Map.of("version", 1, "sessionId", 9, "userId", USER,
                "through", 90, "text", "用户计划内部研讨会，预算最初为 600 元，会场固定在青竹厅。")));
        remember("user", "调整一下，活动预算改为 480 元，场地不变。");
        remember("assistant", "收到，会按新的预算考虑。");
        String answer = ask(false, "请深入比较甲方案 520 元和乙方案 450 元，按刚才定的预算选一个，不允许超支。只给场地、新预算和推荐方案。");
        assertTrue(answer.contains("青竹厅") && answer.contains("480") && answer.contains("乙"), answer);
        assertTrue(calls.isEmpty());
    }

    @Test void assistantChangesBotNickname()
    {
        String answer = ask(false, "请把星桥项目群的群机器人昵称修改为“小桥”，仅调整昵称，保持启用状态不变。");
        var capture = ArgumentCaptor.forClass(UpdateGroupBotRequest.class);
        verify(bots).updateBot(eq(USER), eq(GROUP), capture.capture());
        assertEquals("小桥", capture.getValue().getBotName());
        assertNull(capture.getValue().getEnabled(), "改昵称不能连带修改开关");
        assertTrue(answer.contains("小桥"), answer);
    }

    private void voteHelp(boolean group)
    {
        String answer = ask(group, "只想问问群里怎么发起投票，不要发起。");
        assertFalse(answer.startsWith("@@IM_BOT_CONFIRM_CARD@@"));
        assertTrue(answer.contains("截止") && answer.matches("(?s).*(可选|手动|不填|非必|不写|不用填|可以不|可不|不设).*"), answer);
        assertTrue(calls.isEmpty(), calls::toString);
        verify(votes, never()).create(any(), any(), any());
    }

    @Test void groupConsultationDoesNotCreateVote() { voteHelp(true); }
    @Test void assistantConsultationDoesNotCreateVote() { voteHelp(false); }

    @Test void assistantCreatesVoteWithoutInventingDeadline()
    {
        String answer = ask(false, "在星桥项目群发起一个投票，标题是午餐，选项是面条和米饭。");
        var capture = ArgumentCaptor.forClass(CreateGroupVoteRequest.class);
        verify(votes).create(eq(USER), eq(GROUP), capture.capture());
        assertNull(capture.getValue().getEndTime());
        assertTrue(capture.getValue().getOptions().containsAll(List.of("面条", "米饭")));
        assertTrue(answer.contains("午餐"), answer);
    }

    @Test void assistantConsultationDoesNotChangeBot()
    {
        String answer = ask(false, "只想知道星桥项目群的机器人怎么改昵称，先别改。");
        assertTrue(answer.contains("群管理") && answer.contains("保存"), answer);
        verify(bots, never()).updateBot(any(), any(), any());
    }
}
