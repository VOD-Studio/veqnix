package com.lxq.cloud.module.im.group.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lxq.cloud.module.im.attachment.ImAttachmentDescriptor;
import com.lxq.cloud.module.im.attachment.ImAttachmentService;
import com.lxq.cloud.module.im.event.ImVisibilityChangedEvent;
import com.lxq.cloud.module.im.federation.ImFederationStore;
import com.lxq.cloud.module.im.group.dto.SendGroupMessageRequest;
import com.lxq.cloud.module.im.group.dto.SendGroupMessageRequest.MentionRange;
import com.lxq.cloud.module.im.group.entity.ImGroup;
import com.lxq.cloud.module.im.group.entity.ImGroupMember;
import com.lxq.cloud.module.im.group.entity.ImGroupMessage;
import com.lxq.cloud.module.im.group.event.ImGroupActionEvent;
import com.lxq.cloud.module.im.group.event.ImGroupMessageCreatedEvent;
import com.lxq.cloud.module.im.group.mapper.ImGroupMapper;
import com.lxq.cloud.module.im.group.mapper.ImGroupMemberMapper;
import com.lxq.cloud.module.im.group.mapper.ImGroupMessageMapper;
import com.lxq.cloud.module.im.group.vo.ImGroupMessageVO;
import com.lxq.cloud.module.im.group.vo.ImGroupReadSummaryVO;
import com.lxq.cloud.module.im.group.vo.ImMentionVO;
import com.lxq.cloud.module.im.mapper.ImUserMapper;
import com.lxq.cloud.module.im.service.ImMessageContentValidator;
import com.lxq.cloud.module.im.vo.ImUserVO;
import com.lxq.cloud.module.im.vo.ImVisibilityVO;
import com.lxq.common.core.exception.ServiceException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 群消息核心事务的单元测试：落库与未读扩散、幂等去重、入群水位与撤回窗口。
 */
@ExtendWith(MockitoExtension.class)
class ImGroupMessageServiceTest
{
    @Mock
    private ImFederationStore federation;
    @Mock
    private ImGroupMessageMapper messageMapper;

    @Mock
    private ImGroupMapper groupMapper;

    @Mock
    private ImGroupMemberMapper memberMapper;

    @Mock
    private ImGroupService groupService;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    @Mock
    private ImAttachmentService attachmentService;

    @Mock
    private ImUserMapper userMapper;

    /** 内容校验器用真实实例（校验逻辑即被测对象的一部分） */
    @Spy
    private ImMessageContentValidator contentValidator = new ImMessageContentValidator(new ObjectMapper());

    @InjectMocks
    private ImGroupMessageService groupMessageService;

    @BeforeAll
    static void initTableInfo()
    {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), ImGroupMessage.class);
    }

    @Test
    void mediaCursorFiltersBothDirectionsInsideVisibleHistory()
    {
        when(groupService.requireActiveMember(10L, 3L)).thenReturn(member(3L, 5L));
        when(messageMapper.selectList(any())).thenAnswer(call -> {
            com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<?> query = call.getArgument(0);
            assertThat(query.getSqlSegment()).contains("msg_type IN", "sender_hidden", "im_group_message_hidden");
            return java.util.List.of();
        });
        groupMessageService.historyWindow(3L, 10L, 12, "around", 90L, true);
        verify(messageMapper, org.mockito.Mockito.times(2)).selectList(any());
    }

    @Test
    void ignoredBotCardWithoutDuplicateIsNotASuccessfulReply()
    {
        when(messageMapper.insertIdempotently(any())).thenReturn(0);
        assertThatThrownBy(() -> groupMessageService.sendBotCard(10L,
                ImMessageContentValidator.BOT_CONFIRMATION_MESSAGE_TYPE, "{}", "bot-reply-100", null))
                .isInstanceOf(ServiceException.class).hasMessageContaining("保存失败");
        verify(groupMapper, never()).updateAfterMessage(any(), any(), any());
        verify(eventPublisher, never()).publishEvent(any(Object.class));
    }

    @Test
    void duplicateBotCardReturnsPersistedMessageWithoutPushingAgain()
    {
        var card = message(101L, 10L, ImGroupBotService.BOT_USER_ID, "bot-reply-100", "{}");
        card.setMsgType(ImMessageContentValidator.BOT_CONFIRMATION_MESSAGE_TYPE);
        when(messageMapper.selectByClientMessage(ImGroupBotService.BOT_USER_ID, "bot-reply-100"))
                .thenReturn(null, card);
        when(messageMapper.insertIdempotently(any())).thenReturn(0);
        var result = groupMessageService.sendBotCard(10L, card.getMsgType(), "{}", "bot-reply-100", null);
        assertThat(result.getMsgId()).isEqualTo(101L);
        verify(eventPublisher, never()).publishEvent(any(Object.class));
    }

    @Test
    void confirmationCardInSharedGroupReachesLocalTimeline()
    {
        when(federation.findRoom(10L)).thenReturn(federatedRoom(false));
        when(messageMapper.insertIdempotently(any())).thenAnswer(invocation -> {
            invocation.<ImGroupMessage>getArgument(0).setId(101L);
            return 1;
        });
        when(groupMapper.updateAfterMessage(any(), any(), any())).thenReturn(1);
        when(groupService.activeMemberIds(10L)).thenReturn(List.of(1L, 2L));
        var result = groupMessageService.sendBotCard(10L, ImMessageContentValidator.BOT_CONFIRMATION_MESSAGE_TYPE,
                "{\"action\":\"remove\"}", "bot-reply-100", 0L);
        assertThat(result.getMsgId()).isEqualTo(101L);
        assertThat(result.getMsgType()).isEqualTo(13);
        verify(memberMapper).incrementUnreadExceptSender(10L, ImGroupBotService.BOT_USER_ID);
        verify(eventPublisher).publishEvent(new ImGroupMessageCreatedEvent(result, List.of(1L, 2L)));
    }

    @Test
    void shouldQueueFederatedMessageWithoutPublishingBeforeConfirmation()
    {
        SendGroupMessageRequest request = request(10L, "跨站消息", "web-group-federation-0001");
        when(federation.isEnabled()).thenReturn(true);
        when(federation.findRoom(10L)).thenReturn(federatedRoom(false));
        when(federation.appendMessage(any())).thenReturn(true);
        when(groupService.requireActiveMember(10L, 1L)).thenReturn(member(1L, 0L));
        when(messageMapper.insertIdempotently(any(ImGroupMessage.class))).thenAnswer(invocation -> {
            invocation.<ImGroupMessage>getArgument(0).setId(101L);
            return 1;
        });

        ImGroupMessageVO result = groupMessageService.send(1L, request);

        assertThat(result.getMsgId()).isEqualTo(101L);
        ArgumentCaptor<ImGroupMessage> queued = ArgumentCaptor.forClass(ImGroupMessage.class);
        verify(federation).appendMessage(queued.capture());
        assertThat(queued.getValue().getContent()).isEqualTo("跨站消息");
        verify(groupMapper).lockGroup(10L);
        verify(groupMapper, never()).updateAfterMessage(any(), any(), any());
        verify(memberMapper, never()).incrementUnreadExceptSender(any(), any());
        verify(eventPublisher, never()).publishEvent(any(Object.class));
    }

    @Test
    void shouldLeaveArchivedMirrorReadOnly()
    {
        when(federation.findRoom(10L)).thenReturn(
                new ImFederationStore.Room(10L, "01KB0000000000000000000000@peer.example", "peer.example", "mirror", true));
        when(groupService.requireActiveMember(10L, 1L)).thenReturn(member(1L, 0L));

        assertThatThrownBy(() -> groupMessageService.send(1L, request(10L, "新消息", "web-group-federation-0002")))
                .isInstanceOf(ServiceException.class).hasMessageContaining("已归档");
        verify(messageMapper, never()).insertIdempotently(any(ImGroupMessage.class));
    }

    @Test
    void shouldWaitForFederatedRedactionBeforeClearingStoredContent()
    {
        ImGroupMessage original = message(101L, 10L, 1L, "web-group-federation-0001", "原文");
        when(federation.findRoom(10L)).thenReturn(federatedRoom(false));
        when(federation.appendRedaction(original)).thenReturn(true);
        when(groupMapper.lockGroupByMessageId(101L)).thenReturn(10L);
        when(messageMapper.selectById(101L)).thenReturn(original);
        when(groupService.requireActiveMember(10L, 1L)).thenReturn(member(1L, 0L));

        assertThat(groupMessageService.revoke(1L, 101L).getContent()).isEqualTo("原文");

        verify(federation).appendRedaction(original);
        verify(messageMapper, never()).revokeMessage(101L);
        verify(eventPublisher, never()).publishEvent(any(Object.class));
    }

    private static ImFederationStore.Room federatedRoom(boolean archived)
    {
        return new ImFederationStore.Room(10L, "01KB0000000000000000000000@im.example", "im.example", "owner", archived);
    }

    @ParameterizedTest
    @ValueSource(strings = {"ordinary", "closed", "owner", "mirror"})
    void shouldBindGroupAttachmentAndIncludeOnlyItsOwnedMetadata(String status) throws Exception
    {
        boolean active = "owner".equals(status) || "mirror".equals(status);
        switch (status)
        {
            case "closed" -> when(federation.findRoom(10L)).thenReturn(federatedRoom(true));
            case "owner" -> when(federation.findRoom(10L)).thenReturn(federatedRoom(false));
            case "mirror" -> when(federation.findRoom(10L)).thenReturn(
                    new ImFederationStore.Room(10L, "room@peer.example", "peer.example", "mirror", false));
            default -> { }
        }
        String attachmentId = "16a831f8-5599-4be6-99f9-f0549682cb75";
        SendGroupMessageRequest request = request(10L, "{\"attachmentId\":\"" + attachmentId + "\"}", "web-group-file-0001");
        request.setMsgType(9);
        when(groupService.requireActiveMember(10L, 1L)).thenReturn(member(1L, 0L));
        when(attachmentService.requireOwned(1L, attachmentId))
                .thenReturn(new ImAttachmentDescriptor(attachmentId, "安排.pdf", 3200, "application/pdf"));
        when(messageMapper.insertIdempotently(any(ImGroupMessage.class))).thenAnswer(invocation -> {
            invocation.<ImGroupMessage>getArgument(0).setId(101L);
            return 1;
        });
        when(groupMapper.updateAfterMessage(any(), any(), any())).thenReturn(1);
        when(memberMapper.updateSenderRead(10L, 1L, 101L)).thenReturn(1);

        ImGroupMessageVO result = groupMessageService.send(1L, request);

        var descriptor = new ObjectMapper().readTree(result.getContent());
        assertThat(descriptor.path("name").asText()).isEqualTo("安排.pdf");
        assertThat(descriptor.has("url")).isFalse();
        verify(attachmentService).bind(1L, attachmentId, 101L, true);
        verify(federation, active ? org.mockito.Mockito.times(1) : never()).appendMessage(any());
        verify(memberMapper).incrementUnreadExceptSender(10L, 1L);
    }

    @Test
    void shouldPersistAndFanOutUnreadExceptSender()
    {
        SendGroupMessageRequest request = request(10L, "  大家好  ", "web-group-0001");
        when(groupService.requireActiveMember(10L, 1L)).thenReturn(member(1L, 0L));
        when(messageMapper.selectByClientMessage(1L, request.getClientMsgId())).thenReturn(null);
        when(messageMapper.insertIdempotently(any(ImGroupMessage.class))).thenAnswer(invocation -> {
            invocation.<ImGroupMessage>getArgument(0).setId(101L);
            return 1;
        });
        when(groupMapper.updateAfterMessage(any(), any(), any())).thenReturn(1);
        when(memberMapper.updateSenderRead(any(), any(), any())).thenReturn(1);
        when(groupService.activeMemberIds(10L)).thenReturn(List.of(1L, 2L, 3L));

        ImGroupMessageVO result = groupMessageService.send(1L, request);

        assertThat(result.getMsgId()).isEqualTo(101L);
        assertThat(result.getContent()).isEqualTo("大家好");
        assertThat(result.getGroupId()).isEqualTo(10L);
        // 全员未读 +1 排除发送者；发送者已读水位顶到本条
        verify(memberMapper).incrementUnreadExceptSender(10L, 1L);
        verify(memberMapper).updateSenderRead(10L, 1L, 101L);
        // 事件携带事务内成员快照（含发送者多端）
        ArgumentCaptor<Object> event = ArgumentCaptor.forClass(Object.class);
        verify(eventPublisher).publishEvent(event.capture());
        ImGroupMessageCreatedEvent created = (ImGroupMessageCreatedEvent) event.getValue();
        assertThat(created.memberIds()).containsExactly(1L, 2L, 3L);
    }

    @Test
    void shouldReturnExistingWithoutIncreasingUnreadAgain()
    {
        SendGroupMessageRequest request = request(10L, "重复发送", "web-group-0002");
        when(groupService.requireActiveMember(10L, 1L)).thenReturn(member(1L, 0L));
        ImGroupMessage existing = message(102L, 10L, 1L, request.getClientMsgId(), request.getContent());
        when(messageMapper.selectByClientMessage(1L, request.getClientMsgId())).thenReturn(existing);

        ImGroupMessageVO result = groupMessageService.send(1L, request);

        assertThat(result.getMsgId()).isEqualTo(102L);
        verify(messageMapper, never()).insertIdempotently(any());
        verify(memberMapper, never()).incrementUnreadExceptSender(anyLong(), anyLong());
        verify(eventPublisher, never()).publishEvent(any(Object.class));
    }

    @Test
    void shouldRejectSendWhenNotInGroup()
    {
        SendGroupMessageRequest request = request(10L, "你好", "web-group-0003");
        when(groupService.requireActiveMember(10L, 9L))
                .thenThrow(new ServiceException("你不在该群中或群已解散"));

        assertThatThrownBy(() -> groupMessageService.send(9L, request))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("你不在该群中");
        verify(messageMapper, never()).selectByClientMessage(anyLong(), anyString());
    }

    @Test
    void shouldRejectSendWhenMuted()
    {
        // 被禁言成员发消息 → 第一道闸拦截，不触库
        SendGroupMessageRequest request = request(10L, "我还想说", "web-group-0008");
        ImGroupMember muted = member(1L, 0L);
        muted.setMuted(true);
        when(groupService.requireActiveMember(10L, 1L)).thenReturn(muted);

        assertThatThrownBy(() -> groupMessageService.send(1L, request))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("你已被禁言");
        verify(messageMapper, never()).selectByClientMessage(anyLong(), anyString());
        verify(messageMapper, never()).insertIdempotently(any());
    }

    @Test
    void shouldRejectQuoteBeforeJoinWatermark()
    {
        // 入群水位=50：看不到 id<=50 的消息，自然也不能引用
        SendGroupMessageRequest request = request(10L,
                "{\"quoteId\":40,\"quoteText\":\"旧消息\",\"quoteSender\":\"张三\",\"text\":\"回复\"}",
                "web-group-0004");
        request.setMsgType(5);
        when(groupService.requireActiveMember(10L, 1L)).thenReturn(member(1L, 50L));
        when(messageMapper.selectByClientMessage(1L, request.getClientMsgId())).thenReturn(null);
        ImGroupMessage quoted = message(40L, 10L, 2L, "other-client", "旧消息");
        when(messageMapper.selectById(40L)).thenReturn(quoted);

        assertThatThrownBy(() -> groupMessageService.send(1L, request))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("引用的消息不存在");
        verify(messageMapper, never()).insertIdempotently(any());
    }

    @Test
    void shouldRejectRevokeByOtherSender()
    {
        ImGroupMessage message = message(105L, 10L, 2L, "web-group-0005", "内容");
        message.setSendTime(LocalDateTime.now());
        when(groupMapper.lockGroupByMessageId(105L)).thenReturn(10L);
        when(messageMapper.selectById(105L)).thenReturn(message);

        assertThatThrownBy(() -> groupMessageService.revoke(1L, 105L))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("只能撤回自己发送的消息");
        verify(messageMapper, never()).revokeMessage(any());
    }

    @Test
    void shouldRejectRevokeBeyondWindow()
    {
        ImGroupMessage message = message(106L, 10L, 1L, "web-group-0006", "内容");
        message.setSendTime(LocalDateTime.now().minusMinutes(3));
        when(groupMapper.lockGroupByMessageId(106L)).thenReturn(10L);
        when(messageMapper.selectById(106L)).thenReturn(message);
        when(groupService.requireActiveMember(10L, 1L)).thenReturn(member(1L, 0L));

        assertThatThrownBy(() -> groupMessageService.revoke(1L, 106L))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("超过 2 分钟");
        verify(messageMapper, never()).revokeMessage(any());
    }

    @Test
    void shouldRevokeAndFanOutOverwriteToMembersWhoDidNotHideIt()
    {
        ImGroupMessage message = message(107L, 10L, 1L, "web-group-0007", "内容");
        message.setSendTime(LocalDateTime.now());
        when(groupMapper.lockGroupByMessageId(107L)).thenReturn(10L);
        when(messageMapper.selectById(107L)).thenReturn(message);
        when(groupService.requireActiveMember(10L, 1L)).thenReturn(member(1L, 0L));
        when(messageMapper.revokeMessage(107L)).thenReturn(1);
        when(messageMapper.selectVisibleMemberIds(10L, 107L)).thenReturn(List.of(1L, 2L));

        ImGroupMessageVO result = groupMessageService.revoke(1L, 107L);

        assertThat(result.getMsgType()).isEqualTo(4);
        assertThat(result.getContent()).isEmpty();
        ArgumentCaptor<Object> event = ArgumentCaptor.forClass(Object.class);
        verify(eventPublisher).publishEvent(event.capture());
        assertThat(((ImGroupMessageCreatedEvent) event.getValue()).memberIds()).containsExactly(1L, 2L);
    }

    // ------------------------------------------------------------------
    // @提及（22 号脚本）
    // ------------------------------------------------------------------

    @Test
    void shouldResolveMentionsSnapshotAndMarkMentionUnread()
    {
        // @两名成员（其一不在群、其一为发送者本人）→ 仅剩在群的 3 号，昵称按成员表快照
        SendGroupMessageRequest request = request(10L, "@张三 开会了", "web-group-0100");
        request.setMentionUserIds(List.of(3L, 2L, 1L));
        when(groupService.requireActiveMember(10L, 1L)).thenReturn(member(1L, 0L));
        when(messageMapper.selectByClientMessage(1L, request.getClientMsgId())).thenReturn(null);
        when(memberMapper.selectActiveMentionViews(10L, List.of(3L, 2L)))
                .thenReturn(List.of(new ImMentionVO(3L, "张三")));
        when(messageMapper.insertIdempotently(any(ImGroupMessage.class))).thenAnswer(invocation -> {
            invocation.<ImGroupMessage>getArgument(0).setId(201L);
            return 1;
        });
        when(groupMapper.updateAfterMessage(any(), any(), any())).thenReturn(1);
        when(memberMapper.updateSenderRead(any(), any(), any())).thenReturn(1);
        when(groupService.activeMemberIds(10L)).thenReturn(List.of(1L, 3L));

        ImGroupMessageVO result = groupMessageService.send(1L, request);

        assertThat(result.getMentionList()).hasSize(1);
        assertThat(result.getMentionList().get(0).getUserId()).isEqualTo(3L);
        assertThat(result.getMentionList().get(0).getNickName()).isEqualTo("张三");
        verify(memberMapper).markMentionUnread(10L, List.of(3L), 1L);
        verify(memberMapper, never()).markMentionUnreadAll(anyLong(), anyLong());
    }

    @Test
    void storesAndPublishesPublicNamesForRepeatedMentionsByExactUtf16Position()
    {
        String body = "🙂 @私名 @私名 帮忙，再请 @私名";
        int first = body.indexOf('@');
        int second = body.indexOf('@', first + 1);
        int third = body.indexOf('@', second + 1);
        SendGroupMessageRequest request = request(10L, body, "web-group-private-1");
        request.setMentionRanges(List.of(new MentionRange(2L, first, first + 3),
                new MentionRange(3L, second, second + 3), new MentionRange(2L, third, third + 3)));
        when(groupService.requireActiveMember(10L, 1L)).thenReturn(member(1L, 0L));
        when(memberMapper.selectActiveMentionViews(10L, List.of(2L, 3L)))
                .thenReturn(List.of(new ImMentionVO(2L, "公开甲"), new ImMentionVO(3L, "乙")));
        when(messageMapper.insertIdempotently(any(ImGroupMessage.class))).thenAnswer(invocation -> {
            invocation.<ImGroupMessage>getArgument(0).setId(301L);
            return 1;
        });
        when(groupMapper.updateAfterMessage(any(), any(), any())).thenReturn(1);
        when(memberMapper.updateSenderRead(any(), any(), any())).thenReturn(1);

        ImGroupMessageVO result = groupMessageService.send(1L, request);

        assertThat(result.getContent()).isEqualTo("🙂 @公开甲 @乙 帮忙，再请 @公开甲");
        assertThat(result.getMentionList()).extracting(ImMentionVO::getUserId).containsExactly(2L, 3L, 2L);
        assertThat(result.getMentionList()).extracting(item -> result.getContent().substring(item.getStart(), item.getEnd()))
                .containsExactly("@公开甲", "@乙", "@公开甲");
        ArgumentCaptor<ImGroupMessage> stored = ArgumentCaptor.forClass(ImGroupMessage.class);
        verify(messageMapper).insertIdempotently(stored.capture());
        assertThat(stored.getValue().getContent()).isEqualTo(result.getContent());
        assertThat(stored.getValue().getMentionJson()).doesNotContain("私名");
        ArgumentCaptor<Object> event = ArgumentCaptor.forClass(Object.class);
        verify(eventPublisher).publishEvent(event.capture());
        assertThat(((ImGroupMessageCreatedEvent) event.getValue()).message().getContent()).isEqualTo(result.getContent());
        verify(memberMapper).markMentionUnread(10L, List.of(2L, 3L), 1L);
    }

    @Test
    void usesMentionRangesRelativeToTheReplyText() throws Exception
    {
        SendGroupMessageRequest request = request(10L,
                "{\"quoteId\":40,\"quoteText\":\"旧消息 @群成员\",\"quoteSender\":\"张三\",\"text\":\"好， @私名\"}",
                "web-group-quote-1");
        request.setMsgType(ImMessageContentValidator.QUOTED_MESSAGE_TYPE);
        request.setMentionRanges(List.of(new MentionRange(2L, 3, 6)));
        when(groupService.requireActiveMember(10L, 1L)).thenReturn(member(1L, 0L));
        when(messageMapper.selectById(40L)).thenReturn(message(40L, 10L, 3L, "web-existing", "旧消息 @群成员"));
        when(memberMapper.selectActiveMentionViews(10L, List.of(2L)))
                .thenReturn(List.of(new ImMentionVO(2L, "公开称呼")));
        when(messageMapper.insertIdempotently(any(ImGroupMessage.class))).thenAnswer(invocation -> {
            invocation.<ImGroupMessage>getArgument(0).setId(300L);
            return 1;
        });
        when(groupMapper.updateAfterMessage(any(), any(), any())).thenReturn(1);
        when(memberMapper.updateSenderRead(any(), any(), any())).thenReturn(1);

        ImGroupMessageVO result = groupMessageService.send(1L, request);

        assertThat(result.getQuoteSenderId()).isEqualTo(3L);
        var quote = new ObjectMapper().readTree(result.getContent());
        assertThat(quote.path("quoteText").asText()).isEqualTo("旧消息 @群成员");
        assertThat(quote.path("text").asText()).isEqualTo("好， @公开称呼");
        assertThat(result.getMentionList()).containsExactly(new ImMentionVO(2L, "公开称呼", 3, 8));
        assertThat(result.getContent()).doesNotContain("私名");
    }

    @Test
    void resolvesQuotedAuthorsOutsideTheHistoryPageOnlyForVisibleSources()
    {
        var reply = message(81L, 10L, 1L, "a", "{\"quoteId\":40,\"quoteSender\":\"旧名\",\"text\":\"回复\"}");
        var hidden = message(82L, 10L, 1L, "b", "{\"quoteId\":41,\"quoteSender\":\"旧名\",\"text\":\"回复\"}");
        reply.setMsgType(ImMessageContentValidator.QUOTED_MESSAGE_TYPE);
        hidden.setMsgType(ImMessageContentValidator.QUOTED_MESSAGE_TYPE);
        when(groupService.requireActiveMember(10L, 3L)).thenReturn(member(3L, 5L));
        when(messageMapper.selectPage(any(), any())).thenReturn(
                new Page<ImGroupMessage>(1, 2, 2).setRecords(List.of(hidden, reply)));
        when(messageMapper.selectList(any())).thenReturn(List.of(message(40L, 10L, 2L, "source", "原文")));

        var records = groupMessageService.history(3L, 10L, 1, 2).getRecords();
        assertThat(records).extracting(ImGroupMessageVO::getQuoteSenderId).containsExactly(2L, null);
        verify(messageMapper).selectList(any());
    }

    @Test
    void cursorReadsOnlyVisibleWindowWithoutCountingAllMessages()
    {
        when(groupService.requireActiveMember(10L, 3L)).thenReturn(member(3L, 5L));
        when(messageMapper.selectList(any())).thenReturn(List.of(
                message(81L, 10L, 1L, "a", "最新"),
                message(72L, 10L, 1L, "b", "上一条"),
                message(69L, 10L, 1L, "c", "更早")));
        var window = groupMessageService.historyWindow(3L, 10L, 2, "before", 90L);
        assertThat(window.records()).extracting(ImGroupMessageVO::getMsgId).containsExactly(72L, 81L);
        assertThat(window.hasMore()).isTrue();
        verify(messageMapper, never()).selectPage(any(), any());
    }

    @Test
    void exposesIdentifiableLegacyMentionsWithoutLeakingSenderRemarkOrWritingHistory()
    {
        ImGroupMessage old = message(301L, 10L, 1L, "web-group-private-2", "联系 test@公司 或 @我的备注 一下");
        old.setMentionJson(ImMentionCodec.write(List.of(new ImMentionVO(2L, "群昵称"))));
        ImUserVO remark = new ImUserVO();
        remark.setUserId(2L);
        remark.setRemark("我的备注");
        when(userMapper.selectFriendRemarks(1L)).thenReturn(List.of(remark));
        when(groupService.requireActiveMember(10L, 3L)).thenReturn(member(3L, 0L));
        when(messageMapper.selectPage(any(), any())).thenReturn(new Page<ImGroupMessage>(1, 20, 1).setRecords(List.of(old)));

        ImGroupMessageVO visible = groupMessageService.history(3L, 10L, 1, 20).getRecords().get(0);

        assertThat(visible.getContent()).isEqualTo("联系 test@公司 或 @群昵称 一下");
        ImMentionVO span = visible.getMentionList().get(0);
        assertThat(visible.getContent().substring(span.getStart(), span.getEnd())).isEqualTo("@群昵称");
        assertThat(old.getContent()).contains("@我的备注");
    }

    @Test
    void shouldMarkMentionUnreadAllForOwnerAtEveryone()
    {
        // 群主 @所有人 → 哨兵提及 + 全员置位（-1 与个人 id 并存时合并为全员一条 UPDATE）
        SendGroupMessageRequest request = request(10L, "@所有人 通知", "web-group-0101");
        request.setMentionUserIds(List.of(-1L));
        ImGroupMember owner = member(1L, 0L);
        owner.setRole(ImGroupMember.ROLE_OWNER);
        when(groupService.requireActiveMember(10L, 1L)).thenReturn(owner);
        when(messageMapper.selectByClientMessage(1L, request.getClientMsgId())).thenReturn(null);
        when(messageMapper.insertIdempotently(any(ImGroupMessage.class))).thenAnswer(invocation -> {
            invocation.<ImGroupMessage>getArgument(0).setId(202L);
            return 1;
        });
        when(groupMapper.updateAfterMessage(any(), any(), any())).thenReturn(1);
        when(memberMapper.updateSenderRead(any(), any(), any())).thenReturn(1);
        when(groupService.activeMemberIds(10L)).thenReturn(List.of(1L, 2L, 3L));

        ImGroupMessageVO result = groupMessageService.send(1L, request);

        assertThat(result.getMentionList()).hasSize(1);
        assertThat(result.getMentionList().get(0).getUserId()).isEqualTo(-1L);
        assertThat(result.getMentionList().get(0).getNickName()).isEqualTo("所有人");
        verify(memberMapper).markMentionUnreadAll(10L, 1L);
        verify(memberMapper, never()).markMentionUnread(anyLong(), any(), anyLong());
    }

    @Test
    void shouldRejectAtEveryoneFromPlainMember()
    {
        SendGroupMessageRequest request = request(10L, "@所有人 试试", "web-group-0102");
        request.setMentionUserIds(List.of(-1L));
        when(groupService.requireActiveMember(10L, 1L)).thenReturn(member(1L, 0L));

        assertThatThrownBy(() -> groupMessageService.send(1L, request))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("仅群主和管理员可以@所有人");
        verify(messageMapper, never()).insertIdempotently(any());
    }

    @Test
    void shouldRejectIdempotentReplayWithDifferentMentions()
    {
        // 同 clientMsgId 重放但提及集合不同 → 幂等冲突（按用户ID集合比较，昵称快照漂移不算）
        SendGroupMessageRequest request = request(10L, "@张三 到吗", "web-group-0103");
        request.setMentionUserIds(List.of(3L));
        when(groupService.requireActiveMember(10L, 1L)).thenReturn(member(1L, 0L));
        ImGroupMessage existing = message(203L, 10L, 1L, request.getClientMsgId(), request.getContent());
        existing.setMentionJson("[{\"userId\":2,\"nickName\":\"李四\"}]");
        when(messageMapper.selectByClientMessage(1L, request.getClientMsgId())).thenReturn(existing);
        when(memberMapper.selectActiveMentionViews(10L, List.of(3L)))
                .thenReturn(List.of(new ImMentionVO(3L, "张三")));

        assertThatThrownBy(() -> groupMessageService.send(1L, request))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("客户端消息ID已被其他消息使用");
    }

    // ------------------------------------------------------------------
    // 测试数据构造
    // ------------------------------------------------------------------

    @Test
    void shouldRollBackSendWhenSenderRemovedConcurrently()
    {
        // 开头成员校验通过，但拿到群行锁时已被移出（updateSenderRead 带 status 条件匹配 0 行）
        SendGroupMessageRequest request = request(10L, "迟到的消息", "web-group-0099");
        when(groupService.requireActiveMember(10L, 1L)).thenReturn(member(1L, 0L));
        when(messageMapper.selectByClientMessage(1L, request.getClientMsgId())).thenReturn(null);
        when(messageMapper.insertIdempotently(any(ImGroupMessage.class))).thenAnswer(invocation -> {
            invocation.<ImGroupMessage>getArgument(0).setId(199L);
            return 1;
        });
        when(groupMapper.updateAfterMessage(any(), any(), any())).thenReturn(1);
        when(memberMapper.updateSenderRead(10L, 1L, 199L)).thenReturn(0);

        assertThatThrownBy(() -> groupMessageService.send(1L, request))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("不在该群中");
        verify(memberMapper, never()).incrementUnreadExceptSender(any(), any());
        verify(eventPublisher, never()).publishEvent(any());
    }

    @Test
    void shouldRejectConcurrentDoubleRevoke()
    {
        ImGroupMessage message = message(108L, 10L, 1L, "web-group-0008", "内容");
        when(groupMapper.lockGroupByMessageId(108L)).thenReturn(10L);
        when(messageMapper.selectById(108L)).thenReturn(message);
        when(groupService.requireActiveMember(10L, 1L)).thenReturn(member(1L, 0L));
        // 另一请求已先撤回：条件更新匹配 0 行
        when(messageMapper.revokeMessage(108L)).thenReturn(0);

        assertThatThrownBy(() -> groupMessageService.revoke(1L, 108L))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("已被撤回");
        verify(eventPublisher, never()).publishEvent(any());
    }

    @Test
    void shouldCapMentionCount()
    {
        SendGroupMessageRequest request = request(10L, "@很多人", "web-group-0100");
        request.setMentionUserIds(java.util.stream.LongStream.rangeClosed(2, 260).boxed().toList());
        when(groupService.requireActiveMember(10L, 1L)).thenReturn(member(1L, 0L));
        when(messageMapper.selectByClientMessage(1L, request.getClientMsgId())).thenReturn(null);

        assertThatThrownBy(() -> groupMessageService.send(1L, request))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("最多提及");
        verify(memberMapper, never()).selectActiveMentionViews(any(), any());
    }

    @Test
    void shouldCountReadersOnlyForMessagesAfterEachRecipientJoined()
    {
        ImGroupMember earlyReader = member(2L, 0L);
        earlyReader.setLastReadMessageId(101L);
        ImGroupMember lateReader = member(3L, 101L);
        lateReader.setLastReadMessageId(102L);
        when(groupService.requireActiveMember(10L, 1L)).thenReturn(member(1L, 0L));
        when(messageMapper.selectList(any())).thenReturn(List.of(
                message(101L, 10L, 1L, "web-group-0101", "旧消息"),
                message(102L, 10L, 1L, "web-group-0102", "新消息")));
        when(memberMapper.selectRecipientWatermarks(10L, 1L)).thenReturn(List.of(earlyReader, lateReader));

        assertThat(groupMessageService.readSummaries(1L, 10L, List.of(101L, 102L)))
                .containsExactly(new ImGroupReadSummaryVO(101L, 1, 1), new ImGroupReadSummaryVO(102L, 1, 2));
    }

    @Test
    void shouldHideReadersForMessagesByOthersOrBeforeRejoining()
    {
        when(groupService.requireActiveMember(10L, 1L)).thenReturn(member(1L, 101L));
        when(messageMapper.selectById(101L)).thenReturn(message(101L, 10L, 1L, "web-group-0101", "旧消息"));
        when(messageMapper.selectById(102L)).thenReturn(message(102L, 10L, 2L, "web-group-0102", "他人消息"));

        assertThatThrownBy(() -> groupMessageService.readers(1L, 10L, 101L)).isInstanceOf(ServiceException.class);
        assertThatThrownBy(() -> groupMessageService.readers(1L, 10L, 102L)).isInstanceOf(ServiceException.class);
        verify(memberMapper, never()).selectReaders(anyLong(), anyLong(), anyLong());
    }

    @Test
    void shouldPublishReadChangeOnlyWhenWatermarkAdvances()
    {
        ImGroupMember reader = member(2L, 101L);
        ImGroup group = new ImGroup();
        group.setLastMessageId(105L);
        when(groupService.requireActiveMember(10L, 2L)).thenReturn(reader);
        when(groupMapper.selectById(10L)).thenReturn(group);
        when(messageMapper.selectReceiptAuthorIds(10L, 2L, 101L, 105L)).thenReturn(List.of(1L, 3L));

        assertThat(groupMessageService.markRead(2L, 10L).getLastReadMessageId()).isEqualTo(105L);
        reader.setLastReadMessageId(105L);
        groupMessageService.markRead(2L, 10L);

        ArgumentCaptor<ImGroupActionEvent> event = ArgumentCaptor.forClass(ImGroupActionEvent.class);
        verify(eventPublisher).publishEvent(event.capture());
        assertThat(event.getValue().payload().getAction()).isEqualTo("messages_read");
        assertThat(event.getValue().targetUserIds()).containsExactly(1L, 3L);
    }

    private SendGroupMessageRequest request(Long groupId, String content, String clientMsgId)
    {
        SendGroupMessageRequest request = new SendGroupMessageRequest();
        request.setGroupId(groupId);
        request.setContent(content);
        request.setMsgType(1);
        request.setClientMsgId(clientMsgId);
        return request;
    }

    private ImGroupMember member(Long userId, Long joinMessageId)
    {
        ImGroupMember member = new ImGroupMember();
        member.setGroupId(10L);
        member.setUserId(userId);
        member.setRole(ImGroupMember.ROLE_MEMBER);
        member.setStatus(ImGroupMember.STATUS_ACTIVE);
        member.setJoinMessageId(joinMessageId);
        member.setLastReadMessageId(joinMessageId);
        member.setUnreadCount(0);
        member.setMuted(false);
        member.setJoinTime(LocalDateTime.now());
        return member;
    }

    @Test
    void shouldHideSentOrReceivedMessagesWithinTheMembersVisibleHistory()
    {
        when(groupService.requireActiveMember(10L, 1L)).thenReturn(member(1L, 40L));
        when(messageMapper.selectById(44L)).thenReturn(message(44L, 10L, 1L, "client-hide-44", "own"));
        when(messageMapper.selectById(45L)).thenReturn(message(45L, 10L, 2L, "client-hide-45", "other sender"));
        when(messageMapper.selectById(46L)).thenReturn(message(46L, 11L, 1L, "client-hide-46", "other group"));
        when(messageMapper.selectById(39L)).thenReturn(message(39L, 10L, 1L, "client-hide-39", "previous membership"));
        when(messageMapper.hideFromSender(10L, 44L, 1L)).thenReturn(1);
        when(messageMapper.hideFromMember(45L, 1L)).thenReturn(1, 0);
        when(messageMapper.hasVisibleUnreadMention(10L, 1L, 40L)).thenReturn(true);

        groupMessageService.hideMessageForUser(1L, 10L, 44L);
        groupMessageService.hideMessageForUser(1L, 10L, 45L);
        groupMessageService.hideMessageForUser(1L, 10L, 45L);
        assertThatThrownBy(() -> groupMessageService.hideMessageForUser(1L, 10L, 46L)).isInstanceOf(ServiceException.class);
        assertThatThrownBy(() -> groupMessageService.hideMessageForUser(1L, 10L, 39L)).isInstanceOf(ServiceException.class);

        verify(memberMapper).decrementUnreadForHiddenMessage(10L, 1L, 45L, true);
        verify(messageMapper, never()).hideFromSender(10L, 46L, 1L);
        verify(messageMapper, never()).hideFromSender(10L, 39L, 1L);
        verify(messageMapper, never()).hideFromMember(46L, 1L);
        verify(messageMapper, never()).hideFromMember(39L, 1L);
        verify(eventPublisher).publishEvent(new ImVisibilityChangedEvent(1L, new ImVisibilityVO(null, 10L, 44L, true)));
        verify(eventPublisher).publishEvent(new ImVisibilityChangedEvent(1L, new ImVisibilityVO(null, 10L, 45L, true)));
    }

    private ImGroupMessage message(Long id, Long groupId, Long senderId, String clientMsgId, String content)
    {
        ImGroupMessage message = new ImGroupMessage();
        message.setId(id);
        message.setGroupId(groupId);
        message.setSenderId(senderId);
        message.setClientMsgId(clientMsgId);
        message.setContent(content);
        message.setMsgType(1);
        message.setDelFlag("0");
        message.setSendTime(LocalDateTime.now());
        return message;
    }
}
