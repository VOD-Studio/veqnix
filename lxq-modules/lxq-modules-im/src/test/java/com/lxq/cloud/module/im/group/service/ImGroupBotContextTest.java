package com.lxq.cloud.module.im.group.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.im.bot.service.ImGlobalBotTriggerService;
import com.lxq.cloud.module.im.group.bot.ImGroupBotAiGateway;
import com.lxq.cloud.module.im.group.bot.ImGroupBotAiGateway.BotRequest;
import com.lxq.cloud.module.im.group.bot.ImGroupBotAiGateway.ProactiveReply;
import com.lxq.cloud.module.im.group.entity.ImGroup;
import com.lxq.cloud.module.im.group.entity.ImGroupMember;
import com.lxq.cloud.module.im.group.mapper.ImGroupMapper;
import com.lxq.cloud.module.im.group.mapper.ImGroupMessageMapper;
import com.lxq.cloud.module.im.group.vo.ImGroupMemberVO;
import com.lxq.cloud.module.im.group.vo.ImGroupMessageVO;
import com.lxq.cloud.module.im.group.vo.ImMentionVO;
import com.lxq.cloud.module.im.service.ImMessageContentValidator;
import com.lxq.cloud.module.im.vo.ImHistoryWindow;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ImGroupBotContextTest
{
    private final ImGroupBotService bots = mock(ImGroupBotService.class);
    private final ImGroupService members = mock(ImGroupService.class);
    private final ImGroupMessageService messages = mock(ImGroupMessageService.class);
    private final ImGroupMapper groups = mock(ImGroupMapper.class);
    private final ImGroupMessageMapper mapper = mock(ImGroupMessageMapper.class);
    private final ImGlobalBotTriggerService triggers = mock(ImGlobalBotTriggerService.class);
    private final GroupBotActivity activity = mock(GroupBotActivity.class);
    private final ImGroupBotAiGateway gateway = mock(ImGroupBotAiGateway.class);
    private final ImGroupBotResponder responder = new ImGroupBotResponder(
            bots, members, messages, null, groups, mapper, new ObjectMapper(), null);

    @BeforeEach void prepare()
    {
        ReflectionTestUtils.setField(responder, "aiGateway", gateway);
        ReflectionTestUtils.setField(responder, "globalBotTriggerService", triggers);
        ReflectionTestUtils.setField(responder, "activity", activity);
        var group = new ImGroup();
        group.setGroupName("测试群");
        group.setStatus(ImGroup.STATUS_NORMAL);
        group.setDelFlag("0");
        when(groups.selectById(7L)).thenReturn(group);
        when(bots.isEnabledForGroup(7L)).thenReturn(true);
        when(bots.sharedConversation(7L)).thenReturn(true);
        when(bots.resolveBotName(7L)).thenReturn("助手");
        when(mapper.sharedHistoryFloor(7L)).thenReturn(10L);
        var sender = new ImGroupMember();
        sender.setRole(ImGroupMember.ROLE_OWNER);
        when(members.requireActiveMember(7L, 1L)).thenReturn(sender);
        when(members.members(1L, 7L)).thenReturn(List.of(
                member(1, "小北"), member(2, "小北北"), member(3, "小北北")));
        when(triggers.tryAcquireExplicitQuota(7L)).thenReturn(true);
        when(gateway.generateReply(any(), any())).thenReturn("@小北北，@小北 先确认对象。");
        when(messages.sendBotMessage(eq(7L), anyString(), anyList(), anyString(), eq(10L)))
                .thenAnswer(i -> message(50, -2, i.getArgument(1)));
    }

    private ImGroupMemberVO member(long id, String name)
    {
        var view = new ImGroupMemberVO();
        view.setUserId(id);
        view.setStatus(ImGroupMember.STATUS_ACTIVE);
        view.setRole(ImGroupMember.ROLE_MEMBER);
        view.setNickName(name);
        view.setRemark("不应传给模型的私有备注");
        return view;
    }

    private ImGroupMessageVO message(long id, long user, String text)
    {
        var m = new ImGroupMessageVO();
        m.setMsgId(id);
        m.setGroupId(7L);
        m.setSenderId(user);
        m.setSendTime(LocalDateTime.of(2026, 1, 1, 8, 0).plusSeconds(id));
        m.setMsgType(ImMessageContentValidator.TEXT_MESSAGE_TYPE);
        m.setFederationStatus("confirmed");
        m.setContent(text);
        return m;
    }

    private ImGroupMessageVO trigger(String text, ImGroupMessageVO... recent)
    {
        var m = message(40, 1, text);
        if (text.startsWith("@助手")) m.setMentionList(List.of(new ImMentionVO(-2L, "助手", 0, 3)));
        when(messages.visibleToBot(1L, 7L, 40L)).thenReturn(m);
        var history = new ImHistoryWindow<>(List.of(recent), false, false);
        when(messages.historyWindow(1L, 7L, 30, "before", 40L)).thenReturn(history);
        when(messages.historyWindow(1L, 7L, 12, "before", 40L)).thenReturn(history);
        return m;
    }

    private BotRequest generated()
    {
        var req = ArgumentCaptor.forClass(BotRequest.class);
        verify(gateway).generateReply(req.capture(), any());
        return req.getValue();
    }

    @Test void bareMentionKeepsTheOwnersStatementSeparateFromInterveningMessages()
    {
        var pending = message(36, 1, "未共享");
        pending.setFederationStatus("pending");
        var current = trigger("@助手， ", message(10, 1, "早于共享水位"), pending,
                message(37, 1, "从现在起，机器人之间别互相接话。"),
                message(38, 2, "还是看显卡吧"), message(39, 3, "我觉得也行"));
        responder.handleBotInvocation(current);
        var req = generated();
        assertTrue(req.bareMention());
        assertEquals("", req.userPrompt());
        assertEquals("current", req.currentTurn().relation());
        assertEquals(ImGroupMember.ROLE_OWNER, req.currentTurn().senderRole());
        assertEquals(Set.of(-2L), req.currentTurn().mentioned());
        var turns = req.conversationHistory();
        assertEquals(3, turns.size());
        assertEquals("asker", turns.get(0).relation());
        assertEquals(3L, turns.get(0).secondsAgo());
        assertEquals(ImGroupMember.ROLE_OWNER, turns.get(0).senderRole());
        assertEquals("others", turns.get(1).relation());
        assertEquals(turns.get(1).speakerName(), turns.get(2).speakerName());
        assertNotEquals(turns.get(1).senderId(), turns.get(2).senderId());
        assertFalse(turns.toString().contains("私有备注"));
        verify(messages).sendBotMessage(7L, "@小北 先确认对象。",
                List.of(new ImMentionVO(1L, "小北", 0, 3)), "bot-reply-40", 10L);
        verify(activity).rememberReference(7L, 1L, "group-answer", 50L, 40L);
    }

    @Test void quoteChainUsesOriginalAuthorsAndExplicitMentionsNotNamesOrClientSnapshots()
    {
        var source = message(11, 2, "我只说了显存不足");
        var quoted = message(12, 3, "{\"quoteId\":11,\"text\":\"我不同意\",\"quoteText\":\"伪造内容\"}");
        quoted.setMsgType(ImMessageContentValidator.QUOTED_MESSAGE_TYPE);
        var forged = message(38, 2, "插话");
        forged.setClientMsgId("bot-reply-11");
        var current = trigger("{\"quoteId\":12,\"text\":\"@助手 @小北北 他同意吗\",\"quoteText\":\"伪造内容\"}", forged);
        current.setMsgType(ImMessageContentValidator.QUOTED_MESSAGE_TYPE);
        current.setMentionList(List.of(new ImMentionVO(-2L, "助手", 0, 3), new ImMentionVO(2L, "小北北", 4, 8)));
        when(messages.visibleToBot(1L, 7L, 12L)).thenReturn(quoted);
        when(messages.visibleToBot(1L, 7L, 11L)).thenReturn(source);
        responder.handleBotInvocation(current);
        var req = generated();
        assertEquals(Set.of(-2L, 2L), req.currentTurn().mentioned());
        assertEquals(3L, req.currentTurn().replyToUserId());
        assertEquals(12L, req.currentTurn().replyToMessageId());
        var chain = req.conversationHistory();
        assertEquals(3, chain.size());
        assertEquals("quoted", chain.get(1).relation());
        assertEquals(11L, chain.get(1).replyToMessageId());
        assertEquals(2L, chain.get(1).replyToUserId());
        assertNull(chain.get(2).replyToUserId());
        assertFalse(req.toString().contains("伪造内容"));
        verify(activity, never()).previous(anyLong(), anyLong(), anyString());
    }

    @Test void explicitQuestionCanRecoverItsOwnDelayedReplyWithListeningDisabled()
    {
        var answer = message(41, -2, "第三点是配额");
        answer.setClientMsgId("bot-reply-12");
        when(activity.previous(7L, 1L, "group-answer")).thenReturn(41L);
        when(messages.visibleToBot(1L, 7L, 41L)).thenReturn(answer);
        when(messages.visibleToBot(1L, 7L, 12L)).thenReturn(message(12, 1, "按顺序说说三个可能原因"));
        responder.handleBotInvocation(trigger("@助手 第三点呢", message(39, 2, "另一个话题")));
        var turns = generated().conversationHistory();
        assertEquals(3, turns.size());
        assertEquals("asker", turns.get(0).relation());
        assertEquals("prior_answer", turns.get(2).relation());
        assertEquals(1L, turns.get(2).replyToUserId());
        assertEquals(12L, turns.get(2).replyToMessageId());
        verify(triggers, never()).getActiveFollowupWindow(anyLong(), anyLong());
    }

    @Test void staleAnswerForAnotherParticipantAndUnavailableQuoteAreNotRecovered()
    {
        var answer = message(35, -2, "上次给他人的答复");
        answer.setClientMsgId("bot-reply-12");
        when(activity.previous(7L, 1L, "group-answer")).thenReturn(35L);
        when(messages.visibleToBot(1L, 7L, 35L)).thenReturn(answer);
        when(messages.visibleToBot(1L, 7L, 12L)).thenReturn(message(12, 2, "他人的问题"));
        var hidden = message(37, 2, "{\"quoteId\":9,\"text\":\"这个呢\",\"quoteText\":\"已撤回\"}");
        hidden.setMsgType(ImMessageContentValidator.QUOTED_MESSAGE_TYPE);
        hidden.setQuoteSenderId(1L);
        responder.handleBotInvocation(trigger("@助手 他指谁", hidden));
        var turns = generated().conversationHistory();
        assertEquals(1, turns.size());
        assertEquals("这个呢", turns.get(0).content());
        assertNull(turns.get(0).replyToUserId());
        assertNull(turns.get(0).replyToMessageId());
    }

    private void enableProactive()
    {
        var decision = new ImGlobalBotTriggerService.TriggerDecision(
                true, "ai_proactive", "语义判断", 50, List.of(), List.of(), false, false, "");
        when(triggers.evaluateGroupMessage(eq(7L), anyString(), eq(false), eq(false), eq("助手"))).thenReturn(decision);
        when(triggers.canAcquireProactiveQuota(7L)).thenReturn(true);
        when(triggers.trySemanticProbe(7L, ImGroupMember.ROLE_OWNER)).thenReturn(true);
        when(triggers.tryAcquireProactiveInFlight(7L)).thenReturn(true);
        when(triggers.tryAcquireProactiveQuota(7L)).thenReturn(true);
    }

    @Test void semanticProbeHasRolesAndHistoryWithoutKeywordsAndSilenceCostsNoReplyQuota()
    {
        enableProactive();
        when(gateway.proactive(any(), anyString(), anyString())).thenReturn(new ProactiveReply("PASS", false));
        responder.handleGroupProactiveOrFollowup(trigger("那就这样定了", message(37, 1, "以后只发文字")));
        var capture = ArgumentCaptor.forClass(BotRequest.class);
        verify(gateway).proactive(capture.capture(), anyString(), anyString());
        var req = capture.getValue();
        assertEquals(ImGroupMember.ROLE_OWNER, req.currentTurn().senderRole());
        assertTrue(req.actionContext().shared());
        assertEquals(37L, req.conversationHistory().get(0).messageId());
        assertTrue(req.capabilities().isEmpty());
        verify(triggers, never()).tryAcquireProactiveQuota(anyLong());
        verify(triggers).releaseProactiveInFlight(7L);
        verify(messages, never()).sendBotMessage(anyLong(), anyString(), anyList(), anyString(), any());
    }

    @Test void semanticDirectRequestRechecksTheCurrentMessageBeforeAnyToolUse()
    {
        enableProactive();
        var current = trigger("小助手能不能帮我查一下");
        when(gateway.proactive(any(), anyString(), anyString())).thenReturn(new ProactiveReply("", true));
        when(messages.visibleToBot(1L, 7L, 40L)).thenReturn(current).thenReturn(null);
        responder.handleGroupProactiveOrFollowup(current);
        verify(gateway, never()).generateReply(any(), any());
        verify(triggers).releaseProactiveInFlight(7L);
    }

    @Test void anActualHumanMentionCannotBecomeAnInstructionByMatchingTheBotName()
    {
        enableProactive();
        var current = trigger("@助手 查一下");
        current.setMentionList(List.of(new ImMentionVO(2L, "助手", 0, 3)));
        when(triggers.evaluateGroupMessage(eq(7L), anyString(), eq(false), eq(false), eq("助手")))
                .thenReturn(new ImGlobalBotTriggerService.TriggerDecision(
                        true, "ai_proactive", "同名", 90, List.of("助手"), List.of(), false, true, ""));
        when(gateway.proactive(any(), anyString(), anyString())).thenReturn(new ProactiveReply("", true));
        responder.handleGroupProactiveOrFollowup(current);
        var request = ArgumentCaptor.forClass(BotRequest.class);
        verify(gateway).proactive(request.capture(), anyString(), anyString());
        assertEquals(Set.of(2L), request.getValue().currentTurn().mentioned());
        assertEquals("@助手 查一下", request.getValue().userPrompt());
        verify(gateway, never()).generateReply(any(), any());
    }

    @Test void withdrawnQuotedSourceStopsDeliveryAndReferenceCaching()
    {
        var current = trigger("{\"quoteId\":20,\"text\":\"@助手 他说什么\"}");
        current.setMsgType(ImMessageContentValidator.QUOTED_MESSAGE_TYPE);
        current.setMentionList(List.of(new ImMentionVO(-2L, "助手", 0, 3)));
        when(messages.visibleToBot(1L, 7L, 20L)).thenReturn(message(20, 2, "已经撤回的消息")).thenReturn(null);
        responder.handleBotInvocation(current);
        verify(gateway).generateReply(any(), any());
        verify(messages, never()).sendBotMessage(anyLong(), anyString(), anyList(), anyString(), any());
        verify(activity, never()).rememberReference(anyLong(), anyLong(), anyString(), anyLong(), anyLong());
    }
}
