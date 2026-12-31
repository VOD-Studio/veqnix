package com.lxq.cloud.module.im.group.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.im.attachment.ImGroupBotAttachmentReader;
import com.lxq.cloud.module.im.bot.service.ImGlobalBotTriggerService;
import com.lxq.cloud.module.im.federation.ImFederationStore;
import com.lxq.cloud.module.im.group.bot.ImGroupBotAiGateway;
import com.lxq.cloud.module.im.group.dto.UpdateGroupBotRequest;
import com.lxq.cloud.module.im.group.entity.ImGroup;
import com.lxq.cloud.module.im.group.entity.ImGroupBot;
import com.lxq.cloud.module.im.group.entity.ImGroupMember;
import com.lxq.cloud.module.im.group.event.ImGroupMessageCreatedEvent;
import com.lxq.cloud.module.im.group.mapper.ImGroupBotMapper;
import com.lxq.cloud.module.im.group.mapper.ImGroupMapper;
import com.lxq.cloud.module.im.group.mapper.ImGroupMemberMapper;
import com.lxq.cloud.module.im.group.mapper.ImGroupMessageMapper;
import com.lxq.cloud.module.im.group.vo.ImGroupBotVO;
import com.lxq.cloud.module.im.group.vo.ImGroupMessageVO;
import com.lxq.cloud.module.im.group.vo.ImMentionVO;
import com.lxq.cloud.module.im.mapper.ImUserMapper;
import com.lxq.cloud.module.im.vo.ImHistoryWindow;
import com.lxq.cloud.module.im.vo.ImUserVO;
import com.lxq.common.core.exception.ServiceException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.concurrent.Executor;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ImGroupBotServiceTest
{
    private ImGroupBotMapper botMapper;
    private ImGroupMapper groupMapper;
    private ImGroupMemberMapper memberMapper;
    private ImUserMapper userMapper;
    private ImFederationStore federation;
    private ApplicationEventPublisher eventPublisher;
    private ImGroupBotService botService;

    @BeforeEach
    void setUp()
    {
        botMapper = mock(ImGroupBotMapper.class);
        groupMapper = mock(ImGroupMapper.class);
        memberMapper = mock(ImGroupMemberMapper.class);
        userMapper = mock(ImUserMapper.class);
        federation = mock(ImFederationStore.class);
        eventPublisher = mock(ApplicationEventPublisher.class);
        botService = new ImGroupBotService(botMapper, groupMapper, memberMapper, userMapper, federation, eventPublisher);
    }

    @Test
    void onlyOwnerAndAdminCanUpdateBotProfile()
    {
        ImGroup group = new ImGroup();
        group.setId(1L);
        group.setGroupName("测试群");
        group.setStatus("0");
        group.setDelFlag("0");
        when(groupMapper.selectById(1L)).thenReturn(group);

        // 普通成员（role=3）修改必须被拒
        ImGroupMember normalMember = new ImGroupMember();
        normalMember.setGroupId(1L);
        normalMember.setUserId(20L);
        normalMember.setRole(ImGroupMember.ROLE_MEMBER);
        normalMember.setStatus(ImGroupMember.STATUS_ACTIVE);
        when(memberMapper.selectMember(1L, 20L)).thenReturn(normalMember);

        UpdateGroupBotRequest req = new UpdateGroupBotRequest();
        req.setBotName("小星");
        assertThrows(ServiceException.class, () -> botService.updateBot(20L, 1L, req));

        // 管理员（role=2）可以修改机器人昵称和头像
        ImGroupMember adminMember = new ImGroupMember();
        adminMember.setGroupId(1L);
        adminMember.setUserId(10L);
        adminMember.setRole(ImGroupMember.ROLE_ADMIN);
        adminMember.setStatus(ImGroupMember.STATUS_ACTIVE);
        when(memberMapper.selectMember(1L, 10L)).thenReturn(adminMember);
        when(memberMapper.selectActiveMemberIds(1L)).thenReturn(List.of(1L, 10L, 20L));
        ImUserVO adminUser = new ImUserVO();
        adminUser.setUserId(10L);
        adminUser.setNickName("管理员");
        when(userMapper.selectAvailableUserById(10L)).thenReturn(adminUser);

        req.setBotAvatar("/statics/2026/12/bot-avatar.png");
        ImGroupBotVO updated = botService.updateBot(10L, 1L, req);

        assertEquals("小星", updated.getBotName());
        assertEquals("/statics/2026/12/bot-avatar.png", updated.getBotAvatar());
        assertEquals(ImGroupBotService.BOT_USER_ID, updated.getBotUserId());
        verify(botMapper).insert(any(ImGroupBot.class));
        verify(eventPublisher).publishEvent(any(com.lxq.cloud.module.im.group.event.ImGroupActionEvent.class));
    }

    @Test
    void responderStaysSilentUnlessExplicitlyMentioned()
    {
        ImGroupService groupService = mock(ImGroupService.class);
        ImGroupMessageService messageService = mock(ImGroupMessageService.class);
        ImGroupPinService pinService = mock(ImGroupPinService.class);
        ImGroupMessageMapper messageMapper = mock(ImGroupMessageMapper.class);
        ImGroupBotAiGateway gateway = mock(ImGroupBotAiGateway.class);

        ImGroupBotResponder responder = new ImGroupBotResponder(
                botService, groupService, messageService, pinService, groupMapper, messageMapper, new ObjectMapper(),
                mock(ImGroupBotAttachmentReader.class));
        ReflectionTestUtils.setField(responder, "aiGateway", gateway);
        ReflectionTestUtils.setField(responder, "aiChatExecutor", (Executor) Runnable::run);

        ImGroup group = new ImGroup();
        group.setId(1L);
        group.setGroupName("永无止境1");
        group.setStatus("0");
        group.setDelFlag("0");
        when(groupMapper.selectById(1L)).thenReturn(group);

        ImGroupMember sender = new ImGroupMember();
        sender.setGroupId(1L);
        sender.setUserId(1L);
        sender.setRole(ImGroupMember.ROLE_OWNER);
        sender.setStatus(ImGroupMember.STATUS_ACTIVE);
        sender.setJoinMessageId(0L);
        when(groupService.requireActiveMember(1L, 1L)).thenReturn(sender);
        when(groupService.members(1L, 1L)).thenReturn(List.of());

        // 1. 普通消息（未 @ 机器人）→ 严禁发言
        ImGroupMessageVO normal = new ImGroupMessageVO();
        normal.setMsgId(100L);
        normal.setGroupId(1L);
        normal.setSenderId(1L);
        normal.setMsgType(1);
        normal.setContent("大家好");
        normal.setMentionList(List.of());
        responder.onGroupMessageCreated(new ImGroupMessageCreatedEvent(normal, List.of(1L)));
        verify(messageService, never()).sendBotMessage(any(), any(), any(), any(), any());

        // 2. 仅 @所有人（-1）→ 同样严禁发言
        ImGroupMessageVO mentionAll = new ImGroupMessageVO();
        mentionAll.setMsgId(101L);
        mentionAll.setGroupId(1L);
        mentionAll.setSenderId(1L);
        mentionAll.setMsgType(1);
        mentionAll.setContent("@所有人 晚上开会");
        mentionAll.setMentionList(List.of(ImMentionVO.ofAll()));
        responder.onGroupMessageCreated(new ImGroupMessageCreatedEvent(mentionAll, List.of(1L)));
        verify(messageService, never()).sendBotMessage(any(), any(), any(), any(), any());

        // 3. 机器人自己发的消息（senderId = -2）→ 严禁自触发
        ImGroupMessageVO selfMsg = new ImGroupMessageVO();
        selfMsg.setMsgId(102L);
        selfMsg.setGroupId(1L);
        selfMsg.setSenderId(ImGroupBotService.BOT_USER_ID);
        selfMsg.setMsgType(1);
        selfMsg.setContent("我是机器人");
        selfMsg.setMentionList(List.of(new ImMentionVO(ImGroupBotService.BOT_USER_ID, "云小助")));
        responder.onGroupMessageCreated(new ImGroupMessageCreatedEvent(selfMsg, List.of(1L)));
        verify(messageService, never()).sendBotMessage(any(), any(), any(), any(), any());

        // 4. 显式 @机器人（-2）→ 正常唤醒、携带群历史上下文并回复
        ImGroupMessageVO prevMemberMsg = new ImGroupMessageVO();
        prevMemberMsg.setMsgId(90L);
        prevMemberMsg.setGroupId(1L);
        prevMemberMsg.setSenderId(2L);
        prevMemberMsg.setMsgType(1);
        prevMemberMsg.setContent("我回来又做了一个汇报的PPT还没做完");
        ImGroupMessageVO prevBotMsg = new ImGroupMessageVO();
        prevBotMsg.setMsgId(91L);
        prevBotMsg.setGroupId(1L);
        prevBotMsg.setSenderId(ImGroupBotService.BOT_USER_ID);
        prevBotMsg.setMsgType(1);
        prevBotMsg.setContent("辛苦啦，需要帮忙润色PPT大纲可以随时叫我");
        when(messageService.historyWindow(1L,1L,30,"before",103L))
                .thenReturn(new ImHistoryWindow<>(List.of(prevMemberMsg,prevBotMsg),false,false));

        when(gateway.generateReply(argThat(req -> req.conversationHistory() != null
                && req.conversationHistory().size() == 2
                && !req.conversationHistory().get(0).fromBot()
                && req.conversationHistory().get(1).fromBot()), any()))
                .thenReturn("刚看前面王艳说汇报 PPT 还没做完，我可以帮着列个提纲。");
        ImGroupMessageVO mentionBot = new ImGroupMessageVO();
        mentionBot.setMsgId(103L);
        mentionBot.setGroupId(1L);
        mentionBot.setSenderId(1L);
        mentionBot.setMsgType(1);
        mentionBot.setContent("@云小助 帮我查一下关于PPT的聊天记录");
        mentionBot.setMentionList(List.of(new ImMentionVO(ImGroupBotService.BOT_USER_ID, "云小助")));
        when(messageService.visibleToBot(1L,1L,103L)).thenReturn(mentionBot);
        responder.onGroupMessageCreated(new ImGroupMessageCreatedEvent(mentionBot, List.of(1L)));

        verify(messageService, times(1)).sendBotMessage(eq(1L), contains("PPT"), anyList(), eq("bot-reply-103"), isNull());
    }

    @Test
    void failedConfirmationCardRepliesWithTextAndOnlyRecordsDeliveredMessage()
    {
        var groups = mock(ImGroupService.class);
        var messages = mock(ImGroupMessageService.class);
        var gateway = mock(ImGroupBotAiGateway.class);
        var triggers = mock(ImGlobalBotTriggerService.class);
        var mapper = mock(ImGroupMessageMapper.class);
        var bot = mock(ImGroupBotService.class);
        var responder = new ImGroupBotResponder(bot, groups, messages, mock(ImGroupPinService.class),
                groupMapper, mapper, new ObjectMapper(), mock(ImGroupBotAttachmentReader.class));
        ReflectionTestUtils.setField(responder, "aiGateway", gateway);
        ReflectionTestUtils.setField(responder, "globalBotTriggerService", triggers);
        when(bot.isEnabledForGroup(1L)).thenReturn(true);
        when(bot.sharedConversation(1L)).thenReturn(true);
        when(bot.resolveBotName(1L)).thenReturn("助手");
        when(triggers.tryAcquireExplicitQuota(1L)).thenReturn(true);
        var group = new ImGroup();
        group.setStatus("0");
        group.setDelFlag("0");
        when(groupMapper.selectById(1L)).thenReturn(group);
        var sender = new ImGroupMember();
        sender.setRole(ImGroupMember.ROLE_OWNER);
        when(groups.requireActiveMember(1L, 1L)).thenReturn(sender);
        var request = new ImGroupMessageVO();
        request.setMsgId(100L);
        request.setGroupId(1L);
        request.setSenderId(1L);
        request.setMsgType(1);
        request.setFederationStatus("confirmed");
        request.setContent("@助手 把@小北 踢出群聊");
        request.setMentionList(List.of(new ImMentionVO(-2L,"助手",0,3), new ImMentionVO(2L,"小北",5,8)));
        when(messages.visibleToBot(1L, 1L, 100L)).thenReturn(request);
        when(messages.historyWindow(1L, 1L, 30, "before", 100L))
                .thenReturn(new ImHistoryWindow<>(List.of(), false, false));
        String card = "{\"token\":\"deadbeef\"}";
        when(gateway.generateReply(any(), any())).thenReturn("@@IM_BOT_CONFIRM_CARD@@" + card);
        when(messages.sendBotCard(1L, 13, card, "bot-reply-100", 0L))
                .thenThrow(new ServiceException("机器人消息保存失败"));
        when(messages.sendBotMessage(eq(1L), anyString(), anyList(), eq("bot-reply-100"), eq(0L)))
                .thenAnswer(invocation -> {
                    var text = new ImGroupMessageVO();
                    text.setMsgType(1);
                    text.setMsgId(102L);
                    text.setContent(invocation.getArgument(1));
                    return text;
                });
        responder.handleBotInvocation(request, "mention");
        verify(messages).sendBotMessage(eq(1L), argThat(text -> text.contains("尚未执行")
                && !text.contains("deadbeef")), anyList(), eq("bot-reply-100"), eq(0L));
        verify(triggers).recordActualReply(eq(1L), any(), eq("mention"), anyList(), anyString(),
                contains("尚未执行"), eq(1L), anyString());
        verify(triggers).openOrRefreshFollowupWindow(eq(1L), eq(102L), contains("尚未执行"), eq(1L), anyString(), eq(true));
    }

    @Test
    void followupRestoresOnlyTheUsersStillVisibleAnswerOutsideRecentHistory()
    {
        var groups = mock(ImGroupService.class);
        var messages = mock(ImGroupMessageService.class);
        var gateway = mock(ImGroupBotAiGateway.class);
        var triggers = mock(ImGlobalBotTriggerService.class);
        var responder = new ImGroupBotResponder(botService, groups, messages, mock(ImGroupPinService.class),
                groupMapper, mock(ImGroupMessageMapper.class), new ObjectMapper(), mock(ImGroupBotAttachmentReader.class));
        ReflectionTestUtils.setField(responder, "aiGateway", gateway);
        ReflectionTestUtils.setField(responder, "globalBotTriggerService", triggers);
        var group = new ImGroup();
        group.setStatus("0");
        group.setDelFlag("0");
        when(groupMapper.selectById(1L)).thenReturn(group);
        var sender = new ImGroupMember();
        sender.setRole(ImGroupMember.ROLE_MEMBER);
        when(groups.requireActiveMember(1L, 1L)).thenReturn(sender);
        var oldReply = new ImGroupMessageVO();
        oldReply.setMsgId(90L);
        oldReply.setSenderId(ImGroupBotService.BOT_USER_ID);
        oldReply.setMsgType(1);
        oldReply.setContent("前文".repeat(201) + "第三点：确认提醒时间");
        var question = new ImGroupMessageVO();
        question.setMsgId(200L);
        question.setGroupId(1L);
        question.setSenderId(1L);
        question.setMsgType(1);
        question.setContent("第三点展开说说");
        when(triggers.tryAcquireExplicitQuota(1L)).thenReturn(true);
        when(triggers.getActiveFollowupWindow(1L, 1L)).thenReturn(java.util.Optional.of(
                new ImGlobalBotTriggerService.FollowupWindow(3, 3, 90L, "过期片段", 1L, "提问人", true, Long.MAX_VALUE)));
        when(messages.visibleToBot(1L,1L,200L)).thenReturn(question);
        when(messages.visibleToBot(1L,1L,90L)).thenReturn(oldReply).thenReturn(null);
        var personalCommand = new ImGroupMessageVO();
        personalCommand.setMsgId(91L);
        personalCommand.setSenderId(2L);
        personalCommand.setMsgType(1);
        personalCommand.setContent("@小爱 记住我的项目代号是白夜");
        var receipt = new ImGroupMessageVO();
        receipt.setMsgId(92L);
        receipt.setSenderId(ImGroupBotService.BOT_USER_ID);
        receipt.setMsgType(1);
        receipt.setContent("记住了，项目代号为白夜。");
        when(messages.historyWindow(1L,1L,30,"before",200L))
                .thenReturn(new ImHistoryWindow<>(List.of(personalCommand, receipt),false,false));
        when(gateway.generateReply(any(),any())).thenReturn("答复");
        responder.handleBotInvocation(question);
        responder.handleBotInvocation(question);
        var requests = org.mockito.ArgumentCaptor.forClass(ImGroupBotAiGateway.BotRequest.class);
        verify(gateway,times(2)).generateReply(requests.capture(),any());
        var restored = requests.getAllValues().get(0).conversationHistory();
        assertEquals(1,restored.size());
        assertTrue(restored.get(0).fromBot());
        assertTrue(restored.get(0).content().contains("第三点：确认提醒时间"));
        assertTrue(requests.getAllValues().get(1).conversationHistory().isEmpty());
    }

    @Test
    void plainGroupResolvesRealMentionsAndReadsTheChosenPhotoUntilRevoked()
    {
        var groups = mock(ImGroupService.class);
        var messages = mock(ImGroupMessageService.class);
        var reader = mock(ImGroupBotAttachmentReader.class);
        var gateway = mock(ImGroupBotAiGateway.class);
        var responder = new ImGroupBotResponder(botService, groups, messages, mock(ImGroupPinService.class),
                groupMapper, mock(ImGroupMessageMapper.class), new ObjectMapper(), reader);
        ReflectionTestUtils.setField(responder, "aiGateway", gateway);
        var group = new ImGroup();
        group.setStatus("0");
        group.setDelFlag("0");
        when(groupMapper.selectById(1L)).thenReturn(group);
        var sender = new ImGroupMember();
        sender.setRole(ImGroupMember.ROLE_MEMBER);
        when(groups.requireActiveMember(1L, 1L)).thenReturn(sender);
        var target = new com.lxq.cloud.module.im.group.vo.ImGroupMemberVO();
        target.setUserId(32L);
        target.setStatus(ImGroupMember.STATUS_ACTIVE);
        target.setNickName("论坛昵称");
        target.setGroupNickname("群名片");
        target.setRemark("我的私人备注");
        when(groups.members(1L, 1L)).thenReturn(List.of(target));
        var photo = new ImGroupMessageVO();
        photo.setMsgId(6719L);
        photo.setGroupId(1L);
        photo.setSenderId(32L);
        photo.setMsgType(2);
        var question = new ImGroupMessageVO();
        question.setMsgId(6720L);
        question.setGroupId(1L);
        question.setSenderId(1L);
        question.setMsgType(1);
        question.setContent("@云小助 @群名片 上图是什么");
        question.setMentionList(List.of(new ImMentionVO(-2L,"云小助",0,4),new ImMentionVO(32L,"群名片",5,9)));
        when(messages.visibleToBot(1L,1L,6720L)).thenReturn(question);
        when(messages.visibleToBot(1L,1L,6719L)).thenReturn(photo).thenReturn(null);
        when(messages.historyWindow(1L,1L,30,"before",6720L))
                .thenReturn(new ImHistoryWindow<>(List.of(photo),false,false));
        var data = new ImGroupBotAiGateway.BotAttachments(
                List.of(new ImGroupBotAiGateway.BotImage("image/jpeg",new byte[]{1},"图")),null,"");
        when(reader.read(1L,photo)).thenReturn(data);
        when(gateway.generateReply(any(),any())).thenAnswer(i -> {
            ImGroupBotAiGateway.BotRequest req = i.getArgument(0);
            ImGroupBotAiGateway.GroupScopeTools tools = i.getArgument(1);
            assertEquals("@群名片 上图是什么",req.userPrompt());
            assertEquals("上图是什么",tools.textWithoutMentions().strip());
            assertEquals(java.util.Set.of(32L),tools.mentioned());
            assertEquals("32=群名片",tools.members());
            assertEquals(1,req.conversationHistory().size());
            assertTrue(req.conversationHistory().get(0).content().contains("消息#6719 发言者=32"));
            assertSame(data,tools.attachment(6719L));
            assertTrue(tools.attachment(6719L).notice().contains("不可见"));
            assertTrue(tools.attachment(6721L).images().isEmpty());
            return "分析结果";
        });
        responder.handleBotInvocation(question);
        verify(reader).read(1L,photo);
        verify(messages).sendBotMessage(eq(1L), contains("分析结果"), anyList(), eq("bot-reply-6720"), isNull());
    }

    @Test
    void capabilityRegistryAndVoteTaskCapabilitiesExecuteWithinGroupScope()
    {
        com.lxq.cloud.module.im.collab.service.ImGroupVoteService voteService =
                mock(com.lxq.cloud.module.im.collab.service.ImGroupVoteService.class);
        com.lxq.cloud.module.im.collab.service.ImGroupTaskService taskService =
                mock(com.lxq.cloud.module.im.collab.service.ImGroupTaskService.class);

        com.lxq.cloud.module.im.collab.vo.ImGroupVoteVO voteVO = new com.lxq.cloud.module.im.collab.vo.ImGroupVoteVO();
        voteVO.setVoteId(88L);
        voteVO.setTitle("中午吃什么");
        voteVO.setMode(1);
        when(voteService.create(eq(1L), eq(1L), any())).thenReturn(voteVO);

        com.lxq.cloud.module.im.collab.vo.ImGroupTaskVO taskVO = new com.lxq.cloud.module.im.collab.vo.ImGroupTaskVO();
        taskVO.setTaskId(99L);
        taskVO.setTitle("今晚提交周报");
        taskVO.setTotal(4);
        when(taskService.create(eq(1L), eq(1L), any())).thenReturn(taskVO);

        var voteCap = new com.lxq.cloud.module.im.group.bot.capabilities.CreateGroupVoteCapability(voteService);
        var taskCap = new com.lxq.cloud.module.im.group.bot.capabilities.CreateGroupTaskCapability(taskService);
        var registry = new com.lxq.cloud.module.im.group.bot.ImGroupBotCapabilityRegistry(List.of(voteCap, taskCap));

        assertEquals(2, registry.all().size());
        assertTrue(registry.summarizeForPrompt().contains("发起群投票"));
        assertTrue(registry.summarizeForPrompt().contains("发布群任务"));

        var ctx = new com.lxq.cloud.module.im.group.bot.ImGroupBotCapability.BotActionContext(
                1L, "永无止境1", 1L, "我为超管", 1, 300L, null);
        String voteResult = voteCap.execute(ctx, java.util.Map.of(
                "title", "中午吃什么",
                "options", List.of("面馆", "川菜", "轻食"),
                "mode", 1));
        assertTrue(voteResult.contains("voteId=88"));
        assertTrue(voteResult.contains("中午吃什么"));

        String taskResult = taskCap.execute(ctx, java.util.Map.of(
                "title", "今晚提交周报",
                "description", "每人发一下本周进展"));
        assertTrue(taskResult.contains("taskId=99"));
        assertTrue(taskResult.contains("今晚提交周报"));
    }
}
