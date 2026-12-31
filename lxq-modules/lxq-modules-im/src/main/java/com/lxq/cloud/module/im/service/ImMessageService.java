package com.lxq.cloud.module.im.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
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
import com.lxq.cloud.module.im.vo.ImHistoryWindow;
import com.lxq.cloud.module.im.vo.ImPageResult;
import com.lxq.cloud.module.im.vo.ImReceiptVO;
import com.lxq.cloud.module.im.vo.ImVisibilityVO;
import com.lxq.common.core.exception.ServiceException;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * 一对一文字消息服务。
 *
 * @author lxq
 */
@Service
@RequiredArgsConstructor
public class ImMessageService
{
    public static final int STATUS_SENT = 0;
    public static final int STATUS_DELIVERED = 1;
    public static final int STATUS_READ = 2;

    /** 已撤回：仅由撤回接口写入，发送通道不接受该类型 */
    private static final int REVOKED_MESSAGE_TYPE = 4;
    private static final int QUOTED_MESSAGE_TYPE = 5;
    private static final int MAX_PAGE_SIZE = 100;
    /** 撤回窗口（分钟），与微信一致 */
    private static final long REVOKE_WINDOW_MINUTES = 2;
    private static final Pattern CLIENT_MESSAGE_ID =
            Pattern.compile("^[A-Za-z0-9][A-Za-z0-9._:-]{7,63}$");

    private final ImMessageMapper messageMapper;
    private final ImConversationMapper conversationMapper;
    private final ImConversationService conversationService;
    private final ApplicationEventPublisher eventPublisher;
    private final ImMessageContentValidator contentValidator;
    private final ImAttachmentService attachmentService;

    /**
     * 先落库并更新未读计数，事务提交后才由事件监听器发起实时推送。
     */
    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public ImMessageVO send(Long senderId, SendMessageRequest request)
    {
        validateSendRequest(senderId, request);
        String content = request.getContent().strip();
        String clientMsgId = request.getClientMsgId().trim();

        ImMessage existing = messageMapper.selectByClientMessage(senderId, clientMsgId);
        if (existing != null)
        {
            assertSameIdempotentRequest(existing, request.getReceiverId(), content, request.getMsgType());
            return ImMessageVO.from(existing);
        }

        ImConversation conversation = conversationService.getOrCreateEntity(senderId, request.getReceiverId());
        if (request.getMsgType() == QUOTED_MESSAGE_TYPE)
        {
            validateQuoteTarget(senderId, conversation.getId(), content);
        }
        String attachmentId = request.getMsgType() == ImMessageContentValidator.FILE_MESSAGE_TYPE
                ? contentValidator.parseAttachmentRequest(content) : null;
        LocalDateTime now = LocalDateTime.now();
        ImMessage message = new ImMessage();
        message.setClientMsgId(clientMsgId);
        message.setConversationId(conversation.getId());
        message.setSenderId(senderId);
        message.setReceiverId(request.getReceiverId());
        message.setContent(attachmentId == null ? content
                : contentValidator.attachmentMessageContent(attachmentService.requireOwned(senderId, attachmentId)));
        message.setMsgType(request.getMsgType());
        message.setMsgStatus(STATUS_SENT);
        message.setDelFlag("0");
        message.setSendTime(now);
        message.setUpdateTime(now);

        int inserted = messageMapper.insertIdempotently(message);
        if (inserted == 0)
        {
            ImMessage duplicate = messageMapper.selectByClientMessage(senderId, clientMsgId);
            if (duplicate == null)
            {
                throw new ServiceException("消息保存失败，请稍后重试");
            }
            assertSameIdempotentRequest(duplicate, request.getReceiverId(), content, request.getMsgType());
            return ImMessageVO.from(duplicate);
        }

        if (attachmentId != null)
        {
            attachmentService.bind(senderId, attachmentId, message.getId(), false);
        }
        if (conversationMapper.updateAfterMessage(conversation.getId(), message.getId(),
                request.getReceiverId(), now) != 1)
        {
            throw new ServiceException("会话状态已变化，消息发送失败");
        }

        ImMessageVO view = ImMessageVO.from(message);
        eventPublisher.publishEvent(new ImMessageCreatedEvent(view));
        return view;
    }

    /**
     * 系统消息（服务端专用 msgType：游戏邀请卡片=7/拍一拍=8）：邀请双方单聊会话落一条
     * 持久化消息并走正常推送链路（双方实时收 message 帧、离线者上线经会话未读/历史兜底）。
     * REQUIRES_NEW：多在 AFTER_COMMIT 事件回调里被调用（GameInviteEventListener），默认
     * REQUIRED 会挂到已完成事务上静默丢失（与 ImNotifyService.create 同款取舍）。
     *
     * @param clientMsgId 幂等键（调用方保证稳定，如 sys-game-invite-{inviteId}；重复插入返回已有消息）
     */
    @Transactional(value = "imTransactionManager", propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public ImMessageVO sendSystemMessage(Long senderId, Long receiverId, int msgType, String content, String clientMsgId)
    {
        if (senderId == null || receiverId == null || receiverId <= 0)
        {
            throw new ServiceException("系统消息参数不合法");
        }
        if (clientMsgId == null || !CLIENT_MESSAGE_ID.matcher(clientMsgId.trim()).matches())
        {
            throw new ServiceException("系统消息ID格式不正确");
        }
        ImMessage existing = messageMapper.selectByClientMessage(senderId, clientMsgId.trim());
        if (existing != null)
        {
            return ImMessageVO.from(existing);
        }
        ImConversation conversation = conversationService.getOrCreateEntity(senderId, receiverId);
        LocalDateTime now = LocalDateTime.now();
        ImMessage message = new ImMessage();
        message.setClientMsgId(clientMsgId.trim());
        message.setConversationId(conversation.getId());
        message.setSenderId(senderId);
        message.setReceiverId(receiverId);
        message.setContent(content);
        message.setMsgType(msgType);
        message.setMsgStatus(STATUS_SENT);
        message.setDelFlag("0");
        message.setSendTime(now);
        message.setUpdateTime(now);
        if (messageMapper.insertIdempotently(message) == 0)
        {
            ImMessage duplicate = messageMapper.selectByClientMessage(senderId, clientMsgId.trim());
            return ImMessageVO.from(duplicate != null ? duplicate : message);
        }
        if (conversationMapper.updateAfterMessage(conversation.getId(), message.getId(), receiverId, now) != 1)
        {
            throw new ServiceException("会话状态已变化，系统消息发送失败");
        }
        ImMessageVO view = ImMessageVO.from(message);
        eventPublisher.publishEvent(new ImMessageCreatedEvent(view));
        return view;
    }

    public ImHistoryWindow<ImMessageVO> historyWindow(Long userId, Long conversationId, int pageSize,
                                                       String cursor, Long anchorId)
    {
        return historyWindow(userId, conversationId, pageSize, cursor, anchorId, false);
    }

    public ImHistoryWindow<ImMessageVO> historyWindow(Long userId, Long conversationId, int pageSize,
                                                       String cursor, Long anchorId, boolean mediaOnly)
    {
        conversationService.getOwned(conversationId, userId);
        return ImHistoryWindow.read(cursor, anchorId, pageSize,
                () -> visibleMessages(userId, conversationId)
                        .in(mediaOnly, "msg_type", ImMessageContentValidator.IMAGE_MESSAGE_TYPE,
                                ImMessageContentValidator.VIDEO_MESSAGE_TYPE), messageMapper::selectList,
                rows -> rows.stream().map(ImMessageVO::from).toList());
    }

    /** 读取单聊会话中对指定用户可见的单条未撤回消息（供全局机器人私聊读取引用/图片/文件）。 */
    public ImMessageVO findVisibleMessage(Long userId, Long conversationId, Long messageId)
    {
        if (userId == null || conversationId == null || messageId == null || messageId <= 0)
        {
            return null;
        }
        conversationService.getOwned(conversationId, userId);
        ImMessage row = messageMapper.selectOne(visibleMessages(userId, conversationId)
                .eq("id", messageId)
                .ne("msg_type", REVOKED_MESSAGE_TYPE)
                .last("LIMIT 1"));
        return row == null ? null : ImMessageVO.from(row);
    }

    private QueryWrapper<ImMessage> visibleMessages(Long userId, Long conversationId)
    {
        return new QueryWrapper<ImMessage>()
                .eq("conversation_id", conversationId)
                .eq("del_flag", "0")
                .and(visible -> visible.ne("sender_id", userId).or().eq("sender_hidden", false))
                .and(visible -> visible.ne("receiver_id", userId).or().eq("receiver_hidden", false));
    }

    public ImPageResult<ImMessageVO> history(Long userId, Long conversationId, long pageNum, long pageSize)
    {
        conversationService.getOwned(conversationId, userId);
        long safePageNum = Math.max(1, pageNum);
        long safePageSize = Math.min(MAX_PAGE_SIZE, Math.max(1, pageSize));
        Page<ImMessage> page = messageMapper.selectPage(new Page<>(safePageNum, safePageSize),
                visibleMessages(userId, conversationId).orderByDesc("send_time", "id"));

        List<ImMessageVO> records = new ArrayList<>(page.getRecords().stream()
                .map(ImMessageVO::from)
                .toList());
        // 数据库取最新页，返回给页面时恢复为从旧到新的阅读顺序。
        Collections.reverse(records);
        return new ImPageResult<>(records, page.getTotal(), page.getCurrent(), page.getSize(),
                page.getCurrent() < page.getPages());
    }

    /**
     * 搜索单聊历史记录（倒序返回最新匹配，支持关键词与 all/media/file/link 分类筛选）。
     */
    public ImPageResult<ImMessageVO> search(Long userId, Long conversationId, String keyword, String category,
                                            long pageNum, long pageSize)
    {
        conversationService.getOwned(conversationId, userId);
        String trimmedKeyword = keyword == null ? "" : keyword.trim();
        String normalizedCategory = category == null ? "all" : category.trim().toLowerCase();
        long safePageNum = Math.max(1, pageNum);
        long safePageSize = Math.min(50, Math.max(1, pageSize));

        LambdaQueryWrapper<ImMessage> query = new LambdaQueryWrapper<ImMessage>()
                .eq(ImMessage::getConversationId, conversationId)
                .eq(ImMessage::getDelFlag, "0")
                .ne(ImMessage::getMsgType, REVOKED_MESSAGE_TYPE)
                .and(visible -> visible.ne(ImMessage::getSenderId, userId)
                        .or().eq(ImMessage::getSenderHidden, false))
                .and(visible -> visible.ne(ImMessage::getReceiverId, userId)
                        .or().eq(ImMessage::getReceiverHidden, false));

        switch (normalizedCategory)
        {
            case "media" -> query.in(ImMessage::getMsgType,
                    ImMessageContentValidator.IMAGE_MESSAGE_TYPE,
                    ImMessageContentValidator.VIDEO_MESSAGE_TYPE);
            case "file" -> query.eq(ImMessage::getMsgType, ImMessageContentValidator.FILE_MESSAGE_TYPE);
            case "link" -> query.in(ImMessage::getMsgType,
                            ImMessageContentValidator.TEXT_MESSAGE_TYPE,
                            ImMessageContentValidator.QUOTED_MESSAGE_TYPE)
                    .and(link -> link.like(ImMessage::getContent, "http://")
                            .or().like(ImMessage::getContent, "https://"));
            default -> {
                // 全部分类：保留文本/引用/文件/媒体/互动等非撤回消息
            }
        }
        if (!trimmedKeyword.isEmpty())
        {
            query.like(ImMessage::getContent, trimmedKeyword);
        }
        query.orderByDesc(ImMessage::getSendTime).orderByDesc(ImMessage::getId);

        Page<ImMessage> page = messageMapper.selectPage(new Page<>(safePageNum, safePageSize), query);
        List<ImMessageVO> records = page.getRecords().stream().map(ImMessageVO::from).toList();
        return new ImPageResult<>(records, page.getTotal(), page.getCurrent(), page.getSize(),
                page.getCurrent() < page.getPages());
    }

    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public void hideMessageForUser(Long userId, Long messageId)
    {
        if (messageId == null || messageId <= 0)
        {
            throw new ServiceException("消息ID不合法");
        }
        // 与已读使用相同的加锁顺序，避免同一条未读在两个请求中重复扣减。
        ImMessage message = messageMapper.selectByIdForUpdate(messageId);
        if (userId == null || message == null || !"0".equals(message.getDelFlag())
                || (!Objects.equals(message.getSenderId(), userId) && !Objects.equals(message.getReceiverId(), userId)))
        {
            throw new ServiceException("消息不存在或无权访问");
        }
        conversationService.getOwned(message.getConversationId(), userId);
        boolean received = Objects.equals(message.getReceiverId(), userId);
        int changed = received ? messageMapper.hideFromReceiver(messageId, userId)
                : messageMapper.hideFromSender(messageId, userId);
        if (changed > 0)
        {
            if (received && message.getMsgStatus() < STATUS_READ)
            {
                conversationMapper.decrementUnread(message.getConversationId(), userId);
            }
            eventPublisher.publishEvent(new ImVisibilityChangedEvent(userId,
                    new ImVisibilityVO(message.getConversationId(), null, messageId, true)));
        }
    }

    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public ImReceiptVO markRead(Long userId, ReadMessagesRequest request)
    {
        if (request == null || request.getConversationId() == null || request.getConversationId() <= 0)
        {
            throw new ServiceException("会话ID不合法");
        }
        ImConversation conversation = conversationService.getOwned(request.getConversationId(), userId);
        int changed = messageMapper.markConversationRead(conversation.getId(), userId);
        conversationMapper.clearUnread(conversation.getId(), userId);
        eventPublisher.publishEvent(new ImUnreadChanged(userId));
        Long maxMessageId = messageMapper.selectMaxReadMessageId(conversation.getId(), userId);
        ImReceiptVO receipt = new ImReceiptVO(conversation.getId(), maxMessageId, STATUS_READ, LocalDateTime.now());
        if (changed > 0 && maxMessageId != null)
        {
            Long peerUserId = Objects.equals(conversation.getUserAId(), userId)
                    ? conversation.getUserBId() : conversation.getUserAId();
            eventPublisher.publishEvent(new ImReceiptCreatedEvent(peerUserId, receipt));
        }
        return receipt;
    }

    /**
     * 撤回自己发送的消息（2 分钟内）。落库改写 msg_type=4 后复用消息创建事件双端推送，
     * 客户端按 msgId 合并覆盖为撤回态；会话列表预览经 JOIN im_message 自动变成"撤回了一条消息"。
     */
    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public ImMessageVO revoke(Long userId, Long messageId)
    {
        if (userId == null)
        {
            throw new ServiceException("登录状态无效");
        }
        if (messageId == null || messageId <= 0)
        {
            throw new ServiceException("消息ID不合法");
        }
        ImMessage message = messageMapper.selectByIdForUpdate(messageId);
        if (message == null || !"0".equals(message.getDelFlag()) || Boolean.TRUE.equals(message.getSenderHidden()))
        {
            throw new ServiceException("消息不存在或已删除");
        }
        if (!Objects.equals(message.getSenderId(), userId))
        {
            throw new ServiceException("只能撤回自己发送的消息");
        }
        if (message.getMsgType() == REVOKED_MESSAGE_TYPE)
        {
            throw new ServiceException("消息已被撤回");
        }
        if (message.getSendTime().isBefore(LocalDateTime.now().minusMinutes(REVOKE_WINDOW_MINUTES)))
        {
            throw new ServiceException("发送超过 2 分钟的消息不能撤回");
        }
        if (messageMapper.revokeMessage(messageId) != 1)
        {
            throw new ServiceException("消息已被撤回");
        }
        message.setMsgType(REVOKED_MESSAGE_TYPE);
        message.setContent("");
        message.setUpdateTime(LocalDateTime.now());
        ImMessageVO view = ImMessageVO.from(message);
        eventPublisher.publishEvent(new ImMessageCreatedEvent(view, !Boolean.TRUE.equals(message.getReceiverHidden())));
        return view;
    }

    /**
     * 按 ID 取发送者仍可操作的消息（AI 撤回预览校验用），不触发已读或推送；
     * 撤回窗口与发送者归属校验仍由 revoke() 在执行时双重把关。
     */
    public ImMessageVO getMessage(Long messageId)
    {
        if (messageId == null || messageId <= 0)
        {
            throw new ServiceException("消息ID不合法");
        }
        ImMessage message = messageMapper.selectById(messageId);
        if (message == null || !"0".equals(message.getDelFlag()) || Boolean.TRUE.equals(message.getSenderHidden()))
        {
            throw new ServiceException("消息不存在或已删除");
        }
        return ImMessageVO.from(message);
    }

    private void validateSendRequest(Long senderId, SendMessageRequest request)
    {
        if (senderId == null)
        {
            throw new ServiceException("登录状态无效");
        }
        if (request == null || request.getReceiverId() == null || request.getReceiverId() <= 0)
        {
            throw new ServiceException("接收者ID不合法");
        }
        contentValidator.normalizeContent(request.getContent());
        request.setMsgType(contentValidator.normalizeMsgType(request.getMsgType()));
        contentValidator.validateMessageType(request.getMsgType(), request.getContent().strip());
        if (request.getClientMsgId() == null
                || !CLIENT_MESSAGE_ID.matcher(request.getClientMsgId().trim()).matches())
        {
            throw new ServiceException("客户端消息ID格式不正确");
        }
    }

    /** 引用的原消息必须存在、未删除、同会话且未被撤回（防跨会话引用/引用已撤回内容）。 */
    private void validateQuoteTarget(Long senderId, Long conversationId, String content)
    {
        long quoteId = contentValidator.extractQuoteId(content);
        ImMessage quoted = messageMapper.selectById(quoteId);
        if (quoted == null || !"0".equals(quoted.getDelFlag())
                || !Objects.equals(quoted.getConversationId(), conversationId)
                || (Objects.equals(quoted.getSenderId(), senderId) && Boolean.TRUE.equals(quoted.getSenderHidden()))
                || (Objects.equals(quoted.getReceiverId(), senderId) && Boolean.TRUE.equals(quoted.getReceiverHidden())))
        {
            throw new ServiceException("引用的消息不存在");
        }
        if (quoted.getMsgType() == REVOKED_MESSAGE_TYPE)
        {
            throw new ServiceException("引用的消息已被撤回");
        }
    }

    private void assertSameIdempotentRequest(ImMessage existing, Long receiverId, String content, Integer msgType)
    {
        if (Boolean.TRUE.equals(existing.getSenderHidden()))
        {
            throw new ServiceException("消息已删除");
        }
        if (!Objects.equals(existing.getReceiverId(), receiverId)
                || !Objects.equals(existing.getMsgType(), msgType)
                || !contentValidator.matchesSendContent(msgType, content, existing.getContent()))
        {
            throw new ServiceException("客户端消息ID已被其他消息使用");
        }
    }
}
