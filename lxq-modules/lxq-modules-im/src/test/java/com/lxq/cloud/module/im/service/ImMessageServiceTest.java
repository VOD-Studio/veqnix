package com.lxq.cloud.module.im.service;

import com.lxq.cloud.module.im.attachment.ImAttachmentDescriptor;
import com.lxq.cloud.module.im.attachment.ImAttachmentService;
import com.lxq.cloud.module.im.dto.ReadMessagesRequest;
import com.lxq.cloud.module.im.dto.SendMessageRequest;
import com.lxq.cloud.module.im.entity.ImConversation;
import com.lxq.cloud.module.im.entity.ImMessage;
import com.lxq.cloud.module.im.event.ImMessageCreatedEvent;
import com.lxq.cloud.module.im.event.ImReceiptCreatedEvent;
import com.lxq.cloud.module.im.event.ImUnreadChanged;
import com.lxq.cloud.module.im.event.ImVisibilityChangedEvent;
import com.lxq.cloud.module.im.mapper.ImConversationMapper;
import com.lxq.cloud.module.im.mapper.ImMessageMapper;
import com.lxq.cloud.module.im.vo.ImMessageVO;
import com.lxq.cloud.module.im.vo.ImReceiptVO;
import com.lxq.cloud.module.im.vo.ImVisibilityVO;
import com.lxq.common.core.exception.ServiceException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import java.time.LocalDateTime;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 消息核心事务的单元测试，重点覆盖先落库、幂等去重和越权前置校验。
 */
@ExtendWith(MockitoExtension.class)
class ImMessageServiceTest
{
    @Mock
    private ImMessageMapper messageMapper;

    @Mock
    private ImConversationMapper conversationMapper;

    @Mock
    private ImConversationService conversationService;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    @Mock
    private ImAttachmentService attachmentService;

    /** 内容校验器用真实实例：本类大量用例正是验证媒体/引用校验文案（2026-09-11 抽取为独立组件） */
    @Spy
    private ImMessageContentValidator contentValidator = new ImMessageContentValidator(new ObjectMapper());

    @InjectMocks
    private ImMessageService messageService;

    @Test
    void mediaCursorFiltersBothDirectionsInsideVisibleHistory()
    {
        when(messageMapper.selectList(any())).thenAnswer(call -> {
            com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<?> query = call.getArgument(0);
            assertThat(query.getSqlSegment()).contains("msg_type IN", "sender_hidden", "receiver_hidden");
            return java.util.List.of();
        });
        messageService.historyWindow(3L, 10L, 12, "around", 90L, true);
        verify(messageMapper, org.mockito.Mockito.times(2)).selectList(any());
    }

    @Test
    void shouldBindUploadedAttachmentOnceAndReturnAuthoritativeMetadataOnRetry() throws Exception
    {
        String attachmentId = "16a831f8-5599-4be6-99f9-f0549682cb75";
        SendMessageRequest request = request(2L, "{\"attachmentId\":\"" + attachmentId + "\"}", "web-file-0001");
        request.setMsgType(9);
        var persisted = new AtomicReference<ImMessage>();
        when(messageMapper.selectByClientMessage(1L, request.getClientMsgId())).thenAnswer(invocation -> persisted.get());
        when(conversationService.getOrCreateEntity(1L, 2L)).thenReturn(conversation(11L, 1L, 2L));
        when(attachmentService.requireOwned(1L, attachmentId))
                .thenReturn(new ImAttachmentDescriptor(attachmentId, "讨论稿.md", 1024, "text/markdown"));
        when(messageMapper.insertIdempotently(any(ImMessage.class))).thenAnswer(invocation -> {
            ImMessage message = invocation.getArgument(0);
            message.setId(101L);
            persisted.set(message);
            return 1;
        });
        when(conversationMapper.updateAfterMessage(any(), any(), any(), any())).thenReturn(1);

        ImMessageVO sent = messageService.send(1L, request);
        ImMessageVO retried = messageService.send(1L, request);

        var descriptor = new ObjectMapper().readTree(sent.getContent());
        assertThat(descriptor.path("name").asText()).isEqualTo("讨论稿.md");
        assertThat(descriptor.path("size").asLong()).isEqualTo(1024);
        assertThat(retried.getContent()).isEqualTo(sent.getContent());
        verify(attachmentService).bind(1L, attachmentId, 101L, false);
        verify(eventPublisher).publishEvent(any(ImMessageCreatedEvent.class));
    }

    @Test
    void shouldPersistMessageAndPublishOnlyAfterConversationUpdated()
    {
        SendMessageRequest request = request(2L, "  你好，平台用户  ", "web-message-0001");
        ImConversation conversation = conversation(11L, 1L, 2L);
        when(messageMapper.selectByClientMessage(1L, request.getClientMsgId())).thenReturn(null);
        when(conversationService.getOrCreateEntity(1L, 2L)).thenReturn(conversation);
        when(messageMapper.insertIdempotently(any(ImMessage.class))).thenAnswer(invocation -> {
            invocation.<ImMessage>getArgument(0).setId(101L);
            return 1;
        });
        when(conversationMapper.updateAfterMessage(any(), any(), any(), any())).thenReturn(1);

        ImMessageVO result = messageService.send(1L, request);

        assertThat(result.getMsgId()).isEqualTo(101L);
        assertThat(result.getContent()).isEqualTo("你好，平台用户");
        assertThat(result.getSenderId()).isEqualTo(1L);
        assertThat(result.getReceiverId()).isEqualTo(2L);
        verify(conversationMapper).updateAfterMessage(11L, 101L, 2L, result.getSendTime());
        ArgumentCaptor<Object> event = ArgumentCaptor.forClass(Object.class);
        verify(eventPublisher).publishEvent(event.capture());
        assertThat(event.getValue()).isInstanceOf(ImMessageCreatedEvent.class);
    }

    @Test
    void shouldReturnExistingMessageWithoutIncreasingUnreadAgain()
    {
        SendMessageRequest request = request(2L, "重复发送", "web-message-0002");
        ImMessage existing = message(102L, 12L, 1L, 2L, request.getClientMsgId(), request.getContent());
        when(messageMapper.selectByClientMessage(1L, request.getClientMsgId())).thenReturn(existing);

        ImMessageVO result = messageService.send(1L, request);

        assertThat(result.getMsgId()).isEqualTo(102L);
        verify(conversationService, never()).getOrCreateEntity(any(), any());
        verify(conversationMapper, never()).updateAfterMessage(any(), any(), any(), any());
        verify(eventPublisher, never()).publishEvent(any(Object.class));
    }

    @Test
    void shouldRejectReusingClientIdForDifferentContent()
    {
        SendMessageRequest request = request(2L, "新正文", "web-message-0003");
        ImMessage existing = message(103L, 12L, 1L, 2L, request.getClientMsgId(), "原正文");
        when(messageMapper.selectByClientMessage(1L, request.getClientMsgId())).thenReturn(existing);

        assertThatThrownBy(() -> messageService.send(1L, request))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("客户端消息ID已被其他消息使用");
        verify(conversationMapper, never()).updateAfterMessage(any(), any(), any(), any());
    }

    @Test
    void shouldRejectBlankContentBeforeDatabaseAccess()
    {
        SendMessageRequest request = request(2L, " \n\t ", "web-message-0004");

        assertThatThrownBy(() -> messageService.send(1L, request))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("消息内容不能为空");
        verify(messageMapper, never()).selectByClientMessage(any(), any());
    }

    @Test
    void shouldPersistVoiceMessageWithMediaTypeAndDuration()
    {
        SendMessageRequest request = request(2L,
                "{\"url\":\"/file/statics/2026/09/06/voice-001.webm\",\"duration\":15}", "web-message-0011");
        request.setMsgType(3);
        ImConversation conversation = conversation(14L, 1L, 2L);
        when(messageMapper.selectByClientMessage(1L, request.getClientMsgId())).thenReturn(null);
        when(conversationService.getOrCreateEntity(1L, 2L)).thenReturn(conversation);
        when(messageMapper.insertIdempotently(any(ImMessage.class))).thenAnswer(invocation -> {
            invocation.<ImMessage>getArgument(0).setId(106L);
            return 1;
        });
        when(conversationMapper.updateAfterMessage(any(), any(), any(), any())).thenReturn(1);

        ImMessageVO result = messageService.send(1L, request);

        assertThat(result.getMsgId()).isEqualTo(106L);
        assertThat(result.getMsgType()).isEqualTo(3);
        assertThat(result.getContent()).contains("/file/statics/2026/09/06/voice-001.webm");
    }

    @Test
    void shouldPersistImageMessageWithoutDuration()
    {
        SendMessageRequest request = request(2L,
                "{\"url\":\"/file/statics/2026/09/06/photo-001.png\"}", "web-message-0012");
        request.setMsgType(2);
        ImConversation conversation = conversation(15L, 1L, 2L);
        when(messageMapper.selectByClientMessage(1L, request.getClientMsgId())).thenReturn(null);
        when(conversationService.getOrCreateEntity(1L, 2L)).thenReturn(conversation);
        when(messageMapper.insertIdempotently(any(ImMessage.class))).thenAnswer(invocation -> {
            invocation.<ImMessage>getArgument(0).setId(107L);
            return 1;
        });
        when(conversationMapper.updateAfterMessage(any(), any(), any(), any())).thenReturn(1);

        assertThat(messageService.send(1L, request).getMsgType()).isEqualTo(2);
    }

    @Test
    void shouldAcceptOriginalFilenameWithSpacesAndChinese()
    {
        // 文件服务保留原文件名 basename（Windows 截图名含空格+中文），媒体路径不得做字符集白名单
        SendMessageRequest request = request(2L,
                "{\"url\":\"/file/statics/2026/09/11/屏幕截图 2025-11-30 132238_20260911120000A001.png\"}",
                "web-message-0017");
        request.setMsgType(2);
        ImConversation conversation = conversation(16L, 1L, 2L);
        when(messageMapper.selectByClientMessage(1L, request.getClientMsgId())).thenReturn(null);
        when(conversationService.getOrCreateEntity(1L, 2L)).thenReturn(conversation);
        when(messageMapper.insertIdempotently(any(ImMessage.class))).thenAnswer(invocation -> {
            invocation.<ImMessage>getArgument(0).setId(108L);
            return 1;
        });
        when(conversationMapper.updateAfterMessage(any(), any(), any(), any())).thenReturn(1);

        assertThat(messageService.send(1L, request).getMsgType()).isEqualTo(2);
    }

    @Test
    void shouldPersistVideoMessageWithOptionalDuration()
    {
        // 视频消息（2026-09-11，msgType=6）：duration 可选（前端尽力读元数据，失败不带）
        SendMessageRequest withDuration = request(2L,
                "{\"url\":\"/file/statics/2026/09/11/录屏 001_20260911120000A002.mp4\",\"duration\":8}",
                "web-message-0018");
        withDuration.setMsgType(6);
        ImConversation conversation = conversation(17L, 1L, 2L);
        when(messageMapper.selectByClientMessage(1L, withDuration.getClientMsgId())).thenReturn(null);
        when(conversationService.getOrCreateEntity(1L, 2L)).thenReturn(conversation);
        when(messageMapper.insertIdempotently(any(ImMessage.class))).thenAnswer(invocation -> {
            invocation.<ImMessage>getArgument(0).setId(109L);
            return 1;
        });
        when(conversationMapper.updateAfterMessage(any(), any(), any(), any())).thenReturn(1);
        assertThat(messageService.send(1L, withDuration).getMsgType()).isEqualTo(6);

        // 不带 duration 同样合法
        SendMessageRequest bare = request(2L,
                "{\"url\":\"/file/statics/2026/09/11/录屏 001_20260911120001A003.mp4\"}",
                "web-message-0019");
        bare.setMsgType(6);
        when(messageMapper.selectByClientMessage(1L, bare.getClientMsgId())).thenReturn(null);
        when(messageMapper.insertIdempotently(any(ImMessage.class))).thenAnswer(invocation -> {
            invocation.<ImMessage>getArgument(0).setId(110L);
            return 1;
        });
        assertThat(messageService.send(1L, bare).getMsgType()).isEqualTo(6);

        // url 缺失/形态不对 → 拒绝
        SendMessageRequest broken = request(2L, "not-json", "web-message-0020");
        broken.setMsgType(6);
        assertThatThrownBy(() -> messageService.send(1L, broken))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("视频消息内容不合法");
    }

    @Test
    void shouldRejectInvalidMediaContent()
    {
        // 图片带了语音时长
        SendMessageRequest imageWithDuration = request(2L,
                "{\"url\":\"/file/statics/a.png\",\"duration\":3}", "web-message-0013");
        imageWithDuration.setMsgType(2);
        assertThatThrownBy(() -> messageService.send(1L, imageWithDuration))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("图片消息不应包含语音时长");

        // 语音缺少时长
        SendMessageRequest voiceWithoutDuration = request(2L,
                "{\"url\":\"/file/statics/a.webm\"}", "web-message-0014");
        voiceWithoutDuration.setMsgType(3);
        assertThatThrownBy(() -> messageService.send(1L, voiceWithoutDuration))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("语音时长");

        // url 不是经网关的相对路径（防外链/绝对地址入库）
        SendMessageRequest externalUrl = request(2L,
                "{\"url\":\"http://evil.example.com/a.png\"}", "web-message-0015");
        externalUrl.setMsgType(2);
        assertThatThrownBy(() -> messageService.send(1L, externalUrl))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("图片消息内容不合法");

        // 未知类型
        SendMessageRequest unknownType = request(2L, "hello", "web-message-0016");
        unknownType.setMsgType(10);
        assertThatThrownBy(() -> messageService.send(1L, unknownType))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("不支持的消息类型");

        verify(messageMapper, never()).insertIdempotently(any(ImMessage.class));
    }

    @Test
    void shouldMarkOnlyCurrentUsersReceivedMessagesAsRead()
    {
        ImConversation conversation = conversation(13L, 1L, 2L);
        ReadMessagesRequest request = new ReadMessagesRequest();
        request.setConversationId(13L);
        when(conversationService.getOwned(13L, 2L)).thenReturn(conversation);
        when(messageMapper.markConversationRead(13L, 2L)).thenReturn(2);
        when(messageMapper.selectMaxReadMessageId(13L, 2L)).thenReturn(105L);

        ImReceiptVO receipt = messageService.markRead(2L, request);

        assertThat(receipt.getStatus()).isEqualTo(ImMessageService.STATUS_READ);
        assertThat(receipt.getMessageId()).isEqualTo(105L);
        verify(conversationMapper).clearUnread(13L, 2L);
        verify(eventPublisher).publishEvent(new ImUnreadChanged(2L));
        ArgumentCaptor<ImReceiptCreatedEvent> event = ArgumentCaptor.forClass(ImReceiptCreatedEvent.class);
        verify(eventPublisher).publishEvent(event.capture());
        assertThat(event.getValue().targetUserId()).isEqualTo(1L);
    }

    @Test
    void shouldHideOnlyTheSendersViewAndSyncOnlyTheirAccount()
    {
        ImMessage sent = message(44L, 13L, 1L, 2L, "client-hide-44", "original");
        sent.setDelFlag("0");
        when(messageMapper.selectById(44L)).thenReturn(sent);
        when(messageMapper.selectByIdForUpdate(44L)).thenReturn(sent);
        when(messageMapper.hideFromSender(44L, 1L)).thenReturn(1, 0);

        messageService.hideMessageForUser(1L, 44L);
        messageService.hideMessageForUser(1L, 44L);

        verify(eventPublisher).publishEvent(new ImVisibilityChangedEvent(1L, new ImVisibilityVO(13L, null, 44L, true)));
        verifyNoInteractions(conversationMapper);
        assertThat(sent.getContent()).isEqualTo("original");
        assertThat(sent.getDelFlag()).isEqualTo("0");

        sent.setSenderHidden(true);
        assertThatThrownBy(() -> messageService.getMessage(44L)).isInstanceOf(ServiceException.class)
                .hasMessageContaining("消息不存在或已删除");
    }

    @Test
    void shouldHideOnlyFromTheRecipientAndDecrementUnreadOnce()
    {
        ImMessage received = message(44L, 13L, 1L, 2L, "client-hide-44", "original");
        received.setDelFlag("0");
        when(messageMapper.selectByIdForUpdate(44L)).thenReturn(received);
        when(messageMapper.hideFromReceiver(44L, 2L)).thenReturn(1, 0);

        messageService.hideMessageForUser(2L, 44L);
        messageService.hideMessageForUser(2L, 44L);

        verify(conversationMapper).decrementUnread(13L, 2L);
        verify(messageMapper, never()).hideFromSender(44L, 1L);
        verify(eventPublisher).publishEvent(new ImVisibilityChangedEvent(2L, new ImVisibilityVO(13L, null, 44L, true)));
        assertThat(received.getMsgStatus()).isEqualTo(ImMessageService.STATUS_SENT);
        assertThat(received.getContent()).isEqualTo("original");
    }

    @Test
    void shouldRejectHidingAMessageOutsideTheConversation()
    {
        ImMessage received = message(44L, 13L, 1L, 2L, "client-hide-44", "original");
        received.setDelFlag("0");
        when(messageMapper.selectByIdForUpdate(44L)).thenReturn(received);

        assertThatThrownBy(() -> messageService.hideMessageForUser(3L, 44L)).isInstanceOf(ServiceException.class)
                .hasMessageContaining("无权访问");
        verify(messageMapper, never()).hideFromSender(any(), any());
        verify(messageMapper, never()).hideFromReceiver(any(), any());
        verifyNoInteractions(conversationMapper);
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void shouldAllowOnlyTheSenderToRevokeWithoutResurfacingTheRecipientsHiddenMessage()
    {
        ImMessage received = message(44L, 13L, 1L, 2L, "client-hide-44", "original");
        received.setDelFlag("0");
        received.setReceiverHidden(true);
        when(messageMapper.selectByIdForUpdate(44L)).thenReturn(received);
        when(messageMapper.revokeMessage(44L)).thenReturn(1);

        assertThatThrownBy(() -> messageService.revoke(2L, 44L)).isInstanceOf(ServiceException.class)
                .hasMessageContaining("只能撤回自己发送的消息");
        assertThat(messageService.revoke(1L, 44L).getMsgType()).isEqualTo(4);

        ArgumentCaptor<ImMessageCreatedEvent> event = ArgumentCaptor.forClass(ImMessageCreatedEvent.class);
        verify(eventPublisher).publishEvent(event.capture());
        assertThat(event.getValue().notifyReceiver()).isFalse();
    }

    private SendMessageRequest request(Long receiverId, String content, String clientMsgId)
    {
        SendMessageRequest request = new SendMessageRequest();
        request.setReceiverId(receiverId);
        request.setContent(content);
        request.setMsgType(1);
        request.setClientMsgId(clientMsgId);
        return request;
    }

    private ImConversation conversation(Long id, Long userAId, Long userBId)
    {
        ImConversation conversation = new ImConversation();
        conversation.setId(id);
        conversation.setUserAId(userAId);
        conversation.setUserBId(userBId);
        return conversation;
    }

    private ImMessage message(Long id, Long conversationId, Long senderId, Long receiverId,
                              String clientMsgId, String content)
    {
        ImMessage message = new ImMessage();
        message.setId(id);
        message.setConversationId(conversationId);
        message.setSenderId(senderId);
        message.setReceiverId(receiverId);
        message.setClientMsgId(clientMsgId);
        message.setContent(content);
        message.setMsgType(1);
        message.setMsgStatus(ImMessageService.STATUS_SENT);
        message.setSendTime(LocalDateTime.now());
        return message;
    }
}
