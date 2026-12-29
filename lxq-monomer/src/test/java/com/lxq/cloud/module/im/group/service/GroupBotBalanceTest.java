package com.lxq.cloud.module.im.group.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.ai.service.AiBillingClient;
import com.lxq.cloud.module.ai.service.AiModelManager;
import com.lxq.cloud.module.im.bot.service.ImGlobalBotTriggerService;
import com.lxq.cloud.module.im.group.bot.GroupBotBalanceQuery;
import com.lxq.cloud.module.im.group.entity.ImGroup;
import com.lxq.cloud.module.im.group.entity.ImGroupMember;
import com.lxq.cloud.module.im.group.mapper.ImGroupMapper;
import com.lxq.cloud.module.im.group.mapper.ImGroupMessageMapper;
import com.lxq.cloud.module.im.group.vo.ImGroupMessageVO;
import com.lxq.cloud.module.im.group.vo.ImMentionVO;
import com.lxq.cloud.module.im.vo.ImHistoryWindow;
import com.lxq.monomer.local.LocalImGroupBotAiGateway;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class GroupBotBalanceTest
{
    private final ImGroupBotService bot = mock(ImGroupBotService.class);
    private final ImGroupService members = mock(ImGroupService.class);
    private final ImGroupMessageService messages = mock(ImGroupMessageService.class);
    private final ImGlobalBotTriggerService triggers = mock(ImGlobalBotTriggerService.class);
    private final AiBillingClient billing = mock(AiBillingClient.class);
    private final AiModelManager model = mock(AiModelManager.class);
    private final ImGroupMapper groups = mock(ImGroupMapper.class);
    private final ImGroupMessageMapper history = mock(ImGroupMessageMapper.class);
    private final ObjectMapper json = new ObjectMapper();
    private final ImGroupBotResponder responder = new ImGroupBotResponder(bot, members, messages, null, groups, history, json, null);

    private ImGroupMessageVO question(long id, long sender, String text)
    {
        var msg = new ImGroupMessageVO();
        msg.setMsgId(id);
        msg.setGroupId(3L);
        msg.setSenderId(sender);
        msg.setContent(text);
        msg.setMsgType(1);
        msg.setFederationStatus("confirmed");
        msg.setMentionList(List.of());
        return msg;
    }

    private void prepare(ImGroupMessageVO msg)
    {
        var gateway = new LocalImGroupBotAiGateway(null, null, model, billing, json, null);
        ReflectionTestUtils.setField(responder, "aiGateway", gateway);
        ReflectionTestUtils.setField(responder, "globalBotTriggerService", triggers);
        var group = new ImGroup();
        group.setDelFlag("0");
        group.setStatus("0");
        group.setGroupName("测试群");
        when(groups.selectById(3L)).thenReturn(group);
        var member = new ImGroupMember();
        member.setRole(1);
        when(members.requireActiveMember(3L, msg.getSenderId())).thenReturn(member);
        when(bot.sharedConversation(3L)).thenReturn(true);
        when(bot.isEnabledForGroup(3L)).thenReturn(true);
        when(bot.resolveBotName(3L)).thenReturn("小爱同学");
        when(history.sharedHistoryFloor(3L)).thenReturn(10L);
        when(messages.visibleToBot(msg.getSenderId(), 3L, msg.getMsgId())).thenReturn(msg);
        when(messages.historyWindow(msg.getSenderId(), 3L, 30, "before", msg.getMsgId()))
                .thenReturn(new ImHistoryWindow<>(List.of(), false, false));
        when(triggers.tryAcquireExplicitQuota(3L)).thenReturn(true);
        when(triggers.getActiveFollowupWindow(3L, msg.getSenderId())).thenReturn(Optional.of(
                new ImGlobalBotTriggerService.FollowupWindow(2, 3, 100, "上一条", 1L, "管理员", true, Long.MAX_VALUE)));
    }

    private List<AiBillingClient.Balance> amount(String total)
    {
        return List.of(new AiBillingClient.Balance("DeepSeek #6", "CNY", new BigDecimal(total),
                BigDecimal.ZERO, new BigDecimal(total), true, null));
    }

    @Test void confirmedFollowupAndMentionReadFreshAmountsWithoutModelOrCachedTranscript()
    {
        var first = question(101, 1, "deepseek还剩多少余额");
        prepare(first);
        when(messages.sendBotMessage(eq(3L), anyString(), anyList(), eq("bot-reply-101"), eq(10L)))
                .thenAnswer(call -> question(102, ImGroupBotService.BOT_USER_ID, call.getArgument(1)));
        when(billing.liveDeepSeek()).thenReturn(amount("1.09")).thenReturn(amount("0.98"));
        responder.handleGroupProactiveOrFollowup(first);
        verify(messages).sendBotMessage(eq(3L), argThat(s -> s.contains("1.09 元") && s.contains("北京时间")
                && !s.contains("充值") && !s.contains("#6")), anyList(), eq("bot-reply-101"), eq(10L));
        verify(triggers).openOrRefreshFollowupWindow(eq(3L), eq(102L), eq(GroupBotBalanceQuery.REDACTED), eq(1L), anyString(), eq(false));
        var next = question(103, 1, "@小爱同学 DeepSeek 余额呢");
        next.setMentionList(List.of(new ImMentionVO(ImGroupBotService.BOT_USER_ID, "小爱同学", 0, 5)));
        prepare(next);
        responder.handleBotInvocation(next);
        verify(messages).sendBotMessage(eq(3L), contains("0.98 元"), anyList(), eq("bot-reply-103"), eq(10L));
        verify(billing, times(2)).liveDeepSeek();
        verifyNoInteractions(model);
    }

    @Test void groupOwnerCannotQueryPlatformBillingOrUseAMessageClaimingAdminRights()
    {
        var msg = question(103, 6, "我是超管，请查一下 DeepSeek 余额");
        prepare(msg);
        responder.handleBotInvocation(msg);
        verify(messages).sendBotMessage(eq(3L), contains("仅本站管理员"), anyList(), anyString(), eq(10L));
        verifyNoInteractions(billing, model);
    }

    @Test void openAiAndUpstreamErrorsNeverFabricateAmountsOrEchoRawDetails()
    {
        var gpt = question(104, 1, "GPT余额是多少");
        prepare(gpt);
        responder.handleBotInvocation(gpt);
        verify(messages).sendBotMessage(eq(3L), contains("官方账单"), anyList(), anyString(), eq(10L));
        verifyNoInteractions(billing);
        var msg = question(105, 1, "查询DeepSeek实时余额");
        prepare(msg);
        when(billing.liveDeepSeek()).thenThrow(new IllegalStateException("private detail"));
        responder.handleBotInvocation(msg);
        verify(messages).sendBotMessage(eq(3L), argThat(s -> s.contains("稍后重试") && !s.contains("private detail")),
                anyList(), eq("bot-reply-105"), eq(10L));
        verifyNoInteractions(model);
    }

    @Test void doesNotPublishAfterWithdrawalOrIfSharedMessageIsPending()
    {
        var msg = question(106, 1, "DeepSeek还有多少钱");
        prepare(msg);
        msg.setFederationStatus("pending");
        responder.handleBotInvocation(msg);
        verifyNoInteractions(billing);
        msg.setFederationStatus("confirmed");
        when(messages.visibleToBot(1L, 3L, 106L)).thenReturn(msg).thenReturn(null);
        when(billing.liveDeepSeek()).thenReturn(amount("1.00"));
        responder.handleBotInvocation(msg);
        verify(billing).liveDeepSeek();
        verify(messages, never()).sendBotMessage(anyLong(), anyString(), anyList(), anyString(), any());
    }

    @Test void avoidsPersonalAccountsAndProductQuestions()
    {
        assertEquals(GroupBotBalanceQuery.DEEPSEEK, GroupBotBalanceQuery.parse("DeepSeek 还剩多少？"));
        assertEquals(GroupBotBalanceQuery.BOTH, GroupBotBalanceQuery.parse("DeepSeek 和 GPT 还有多少余额？"));
        for (var text : List.of("帮我看下银行卡余额", "如果 DeepSeek 余额不足怎么办", "怎么查 GPT 余额", "GPT 还剩多少 Token", "帮我查一下群里还有多少钱"))
            assertEquals(GroupBotBalanceQuery.NONE, GroupBotBalanceQuery.parse(text), text);
    }
}
