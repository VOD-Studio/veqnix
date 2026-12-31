package com.lxq.cloud.module.im.group.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lxq.cloud.module.im.attachment.ImAttachmentService;
import com.lxq.cloud.module.im.bot.service.ImGlobalBotService;
import com.lxq.cloud.module.im.collab.entity.ImGroupTask;
import com.lxq.cloud.module.im.event.ImVisibilityChangedEvent;
import com.lxq.cloud.module.im.event.ImUnreadChanged;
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
import com.lxq.cloud.module.im.group.vo.ImGroupEventVO;
import com.lxq.cloud.module.im.group.vo.ImGroupMessageVO;
import com.lxq.cloud.module.im.group.vo.ImGroupReadAckVO;
import com.lxq.cloud.module.im.group.vo.ImGroupReadSummaryVO;
import com.lxq.cloud.module.im.group.vo.ImGroupReaderVO;
import com.lxq.cloud.module.im.group.vo.ImMentionVO;
import com.lxq.cloud.module.im.mapper.ImUserMapper;
import com.lxq.cloud.module.im.service.ImMessageContentValidator;
import com.lxq.cloud.module.im.vo.ImHistoryWindow;
import com.lxq.cloud.module.im.vo.ImPageResult;
import com.lxq.cloud.module.im.vo.ImVisibilityVO;
import com.lxq.common.core.exception.ServiceException;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * IM 群聊消息服务（收发/历史/已读/撤回）。
 *
 * <p>群聊未读按成员维度计算，已读人数由成员的入群和已读水位推导。
 * 群消息不做离线补推，靠会话列表未读数与进群后拉取历史兜底。</p>
 *
 * <p>@提及（22 号脚本）：mention_json 快照落库（userId=-1 为 @所有人，仅群主/管理员），
 * 被提及者 im_group_member.mention_unread 置位，群已读时随未读一并清除。</p>
 *
 * @author lxq
 */
@Service
@RequiredArgsConstructor
public class ImGroupMessageService
{
    private static final int MAX_PAGE_SIZE = 100;
    /** 撤回窗口（分钟），与单聊/微信一致 */
    private static final long REVOKE_WINDOW_MINUTES = 2;

    /** 单条消息提及人数上限（= 群成员上限，含 @所有人 标记） */
    private static final int MAX_MENTIONS = 200;
    private static final int MAX_MENTION_RANGES = ImMessageContentValidator.MAX_CONTENT_LENGTH / 2;
    private static final Pattern CLIENT_MESSAGE_ID =
            Pattern.compile("^[A-Za-z0-9][A-Za-z0-9._:-]{7,63}$");

    private final ImGroupMessageMapper messageMapper;
    private final ImGroupMapper groupMapper;
    private final ImGroupMemberMapper memberMapper;
    private final ImGroupService groupService;
    private final ImMessageContentValidator contentValidator;
    private final ApplicationEventPublisher eventPublisher;
    private final ImAttachmentService attachmentService;
    private final ImFederationStore federation;
    private final ImUserMapper userMapper;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private ImGroupBotService groupBotService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private ImGlobalBotService globalBotService;

    /**
     * 发送群消息：先落库并更新未读计数，事务提交后由事件监听器逐成员推送。
     */
    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public ImGroupMessageVO send(Long senderId, SendGroupMessageRequest request)
    {
        validateSendRequest(senderId, request);
        String content = request.getContent().strip();
        String clientMsgId = request.getClientMsgId().trim();
        Long groupId = request.getGroupId();

        // 启用联邦与发件箱写入都和群变更串行，避免启用瞬间遗漏一条本地消息。
        if (federation.isEnabled())
        {
            groupMapper.lockGroup(groupId);
        }
        // 未加入的用户无法通过联邦校验结果获知群的状态。
        ImGroupMember member = groupService.requireActiveMember(groupId, senderId);
        ImFederationStore.Room room = federation.findRoom(groupId);
        if (room != null && room.isReadOnly())
        {
            throw new ServiceException("该联邦群已归档，只能查看历史消息");
        }
        // 禁言拦截（REST/WS 同一道闸）
        if (Boolean.TRUE.equals(member.getMuted()))
        {
            throw new ServiceException("你已被禁言，无法发送消息");
        }

        ImGroupMessage existing = messageMapper.selectByClientMessage(senderId, clientMsgId);
        List<MentionRange> ranges = request.getMentionRanges();
        List<ImMentionVO> mentions = resolveMentions(groupId, senderId, member, mentionIds(request));
        if (existing != null) mentions = keepSnapshotNames(mentions, ImMentionCodec.parse(existing.getMentionJson()));
        Map<Long, String> senderRemarks = (ranges == null || ranges.isEmpty()) && ImGroupMentionText.hasPersonalMention(mentions)
                ? ImGroupMentionText.senderRemarks(userMapper, senderId) : Map.of();
        ImGroupMentionText.Result normalized = ImGroupMentionText.publicContent(
                content, request.getMsgType(), mentions, ranges, senderRemarks, contentValidator);

        if (existing != null)
        {
            assertSameIdempotentRequest(existing, groupId, content, normalized, request.getMsgType());
            return toView(existing);
        }

        if (!content.equals(normalized.text()))
        {
            contentValidator.normalizeGroupContent(normalized.text(), request.getMsgType());
            contentValidator.validateMessageType(request.getMsgType(), normalized.text());
        }

        Long quoteSenderId = request.getMsgType() == ImMessageContentValidator.QUOTED_MESSAGE_TYPE
                ? validateQuoteTarget(senderId, groupId, member.getJoinMessageId(), content).getSenderId() : null;
        String attachmentId = request.getMsgType() == ImMessageContentValidator.FILE_MESSAGE_TYPE
                ? contentValidator.parseAttachmentRequest(content) : null;

        mentions = normalized.mentions();

        LocalDateTime now = LocalDateTime.now();
        ImGroupMessage message = new ImGroupMessage();
        message.setClientMsgId(clientMsgId);
        message.setGroupId(groupId);
        message.setSenderId(senderId);
        message.setContent(attachmentId == null ? normalized.text()
                : contentValidator.attachmentMessageContent(attachmentService.requireOwned(senderId, attachmentId)));
        message.setMsgType(request.getMsgType());
        message.setMentionJson(ImMentionCodec.write(mentions));
        message.setDelFlag("0");
        message.setSendTime(now);
        message.setUpdateTime(now);

        int inserted = messageMapper.insertIdempotently(message);
        if (inserted == 0)
        {
            ImGroupMessage duplicate = messageMapper.selectByClientMessage(senderId, clientMsgId);
            if (duplicate == null)
            {
                throw new ServiceException("消息保存失败，请稍后重试");
            }
            assertSameIdempotentRequest(duplicate, groupId, content, normalized, request.getMsgType());
            return toView(duplicate);
        }

        if (attachmentId != null)
        {
            attachmentService.bind(senderId, attachmentId, message.getId(), true);
        }
        if (room != null && !room.archived() && federation.appendMessage(message))
        {
            // 持有站确认后由适配层更新会话预览、未读与实时推送。
            return toView(message);
        }

        if (groupMapper.updateAfterMessage(groupId, message.getId(), now) != 1)
        {
            throw new ServiceException("群状态已变化，消息发送失败");
        }
        // 已持有群行锁：复核发送者仍在群（开头的成员校验与此处之间可能刚被移出/退群——成员变更同样先锁群行，
        // 移出事务提交后这里才拿到锁）。updateSenderRead 带 status='0' 条件，匹配 0 行即已不在群，整体回滚
        if (memberMapper.updateSenderRead(groupId, senderId, message.getId()) != 1)
        {
            throw new ServiceException("你不在该群中或群已解散");
        }
        // 全员未读 +1（排除发送者）
        memberMapper.incrementUnreadExceptSender(groupId, senderId);
        // 被提及者"有人@我"标记置位（@所有人走全员 UPDATE；虚拟机器人 -2 不写成员表）
        if (mentions.stream().anyMatch(mention -> mention.getUserId() == ImMentionVO.ALL_USER_ID))
        {
            memberMapper.markMentionUnreadAll(groupId, senderId);
        }
        else if (!mentions.isEmpty())
        {
            List<Long> realMentionIds = mentions.stream()
                    .map(ImMentionVO::getUserId)
                    .filter(id -> id != null && id > 0)
                    .distinct()
                    .toList();
            if (!realMentionIds.isEmpty())
            {
                memberMapper.markMentionUnread(groupId, realMentionIds, senderId);
            }
        }

        ImGroupMessageVO view = room == null ? ImGroupMessageVO.from(message) : toView(message);
        view.setQuoteSenderId(quoteSenderId);
        // 推送目标事务内快照（含发送者本人：message_ack 之外的多端同步）
        eventPublisher.publishEvent(new ImGroupMessageCreatedEvent(view, groupService.activeMemberIds(groupId)));
        return view;
    }

    /**
     * 群聊虚拟 AI 机器人发送回复消息（固定 senderId = -2）：
     * 落库、推进群最后消息指针、递增在群成员未读、置位被提及提问者 @我 提醒，并推送实时消息。
     */
    @Transactional(value = "imTransactionManager", propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public ImGroupMessageVO sendBotMessage(Long groupId, String content, List<ImMentionVO> mentions, String clientMsgId,
                                           Long sharedHistoryFloor)
    {
        return persistBot(groupId, content, mentions, clientMsgId, sharedHistoryFloor,
                ImMessageContentValidator.TEXT_MESSAGE_TYPE);
    }

    /** 群机器人结构化卡片消息，沿用机器人虚拟发送者与正常推送链路。 */
    @Transactional(value = "imTransactionManager", propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public ImGroupMessageVO sendBotCard(Long groupId, int msgType, String content, String clientMsgId,
                                        Long sharedHistoryFloor)
    {
        if (msgType != ImMessageContentValidator.GAME_INVITE_MESSAGE_TYPE
                && msgType != ImMessageContentValidator.BOT_CONFIRMATION_MESSAGE_TYPE)
        {
            throw new ServiceException("机器人卡片类型不支持");
        }
        return persistBot(groupId, content, List.of(), clientMsgId, sharedHistoryFloor, msgType);
    }

    @Transactional(value = "imTransactionManager", propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public void sendBotMedia(long groupId, long actor, String content, int type, String key, Long floor)
    {
        if (type != 2 && type != 3 && type != 6) throw new ServiceException("不支持的媒体");
        groupMapper.lockGroup(groupId);
        if (Boolean.TRUE.equals(groupService.requireActiveMember(groupId,actor).getMuted()))
            throw new ServiceException("提问者已禁言");
        contentValidator.validateMessageType(type, content);
        persistBot(groupId,content,List.of(),key,floor,type);
    }

    private ImGroupMessageVO persistBot(Long groupId, String content, List<ImMentionVO> mentions, String clientMsgId,
                                         Long sharedHistoryFloor, int type)
    {
        if (groupId == null || groupId <= 0 || content == null || content.isBlank())
        {
            throw new ServiceException("机器人消息参数不合法");
        }
        String trimmedContent = content.strip();
        String safeClientId = (clientMsgId == null || !CLIENT_MESSAGE_ID.matcher(clientMsgId.trim()).matches())
                ? "bot-" + java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 20)
                : clientMsgId.trim();

        if (federation.isEnabled()) groupMapper.lockGroup(groupId);
        ImFederationStore.Room room = federation.findRoom(groupId);
        // 模型调用期间可能已停用机器人、移出提问者或关闭联邦。发送时在群锁内复核。
        if ((room != null && (!room.isOwner() || room.isDirect()))
                || (groupBotService != null && !groupBotService.isEnabledForGroup(groupId)))
        {
            throw new ServiceException("当前会话的群机器人已停用");
        }
        boolean shared = room != null && !room.archived();
        if (shared != (sharedHistoryFloor != null)
                || (shared && messageMapper.sharedHistoryFloor(groupId) > sharedHistoryFloor))
        {
            throw new ServiceException("群聊可见范围已变化，请重新提问");
        }
        ImGroupMessage existing = messageMapper.selectByClientMessage(ImGroupBotService.BOT_USER_ID, safeClientId);
        if (existing != null)
        {
            return toView(existing);
        }

        List<ImMentionVO> safeMentions = mentions == null ? List.of() : mentions.stream()
                .filter(m -> m != null && m.getUserId() != null && m.getUserId() > 0)
                .toList();
        for (ImMentionVO mention : safeMentions)
        {
            if ((!shared && ImFederationStore.isShadowId(mention.getUserId()))
                    || Boolean.TRUE.equals(groupService.requireActiveMember(groupId, mention.getUserId()).getMuted()))
                throw new ServiceException("提问者已不可用");
        }

        LocalDateTime now = LocalDateTime.now();
        ImGroupMessage message = new ImGroupMessage();
        message.setClientMsgId(safeClientId);
        message.setGroupId(groupId);
        message.setSenderId(ImGroupBotService.BOT_USER_ID);
        message.setContent(trimmedContent);
        message.setMsgType(type);
        message.setMentionJson(ImMentionCodec.write(safeMentions));
        message.setSenderHidden(false);
        message.setDelFlag("0");
        message.setSendTime(now);
        message.setUpdateTime(now);

        if (messageMapper.insertIdempotently(message) == 0)
        {
            // INSERT IGNORE 也会跳过违反 CHECK 的行，只有查到原消息才是幂等命中。
            ImGroupMessage duplicate = messageMapper.selectByClientMessage(ImGroupBotService.BOT_USER_ID, safeClientId);
            if (duplicate == null) throw new ServiceException("机器人消息保存失败，请稍后重试");
            return toView(duplicate);
        }
        if (room != null && !room.archived() && federation.appendMessage(message))
        {
            // 与普通群消息走同一个 ACK，避免重复未读、通知和推送。
            return toView(message);
        }
        if (groupMapper.updateAfterMessage(groupId, message.getId(), now) != 1)
        {
            throw new ServiceException("群状态已变化，机器人消息发送失败");
        }
        memberMapper.incrementUnreadExceptSender(groupId, ImGroupBotService.BOT_USER_ID);
        if (!safeMentions.isEmpty())
        {
            memberMapper.markMentionUnread(groupId,
                    safeMentions.stream().map(ImMentionVO::getUserId).toList(),
                    ImGroupBotService.BOT_USER_ID);
        }

        ImGroupMessageVO view = ImGroupMessageVO.from(message);
        eventPublisher.publishEvent(new ImGroupMessageCreatedEvent(view, groupService.activeMemberIds(groupId)));
        return view;
    }

    /**
     * 群系统消息（拍一拍）：落库+水位/未读维护+全员实时推送，
     * 持久化（刷新/后进群成员均可见——join_message_id 水位之后）。调用方（ImPatService）已做
     * 双方在群校验；系统消息不受禁言拦截（拍一拍是即时互动语义，非发言）。
     * REQUIRES_NEW：兼容 AFTER_COMMIT 回调调用场景。
     */
    @Transactional(value = "imTransactionManager", propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public ImGroupMessageVO sendSystemMessage(Long senderId, Long groupId, int msgType, String content, String clientMsgId)
    {
        return persistSystemMessage(senderId, groupId, msgType, content, clientMsgId, null);
    }

    /** 普通群成员发送游戏开放房间卡片。服务端校验结构后复用系统消息推送链路。 */
    @Transactional(value = "imTransactionManager", propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public ImGroupMessageVO sendGameInviteCard(Long senderId, Long groupId, String content, String clientMsgId)
    {
        contentValidator.validateGameInviteContent(content == null ? "" : content.strip());
        return persistSystemMessage(senderId, groupId, ImMessageContentValidator.GAME_INVITE_MESSAGE_TYPE,
                content.strip(), clientMsgId, null);
    }

    /** 协作卡片与任务或投票在持有群行锁的同一事务中落库。 */
    @Transactional(value = "imTransactionManager", propagation = Propagation.MANDATORY, rollbackFor = Exception.class)
    public ImGroupMessageVO sendCollaborationCard(Long senderId, Long groupId, int msgType, String content,
                                                  String clientMsgId)
    {
        return persistSystemMessage(senderId, groupId, msgType, content, clientMsgId, null);
    }

    @Transactional(value = "imTransactionManager", propagation = Propagation.MANDATORY, rollbackFor = Exception.class)
    public ImGroupMessageVO sendFederatedVoteCard(Long senderId, Long groupId, String content, long voteId,
                                                  Map<String, Object> pollPayload)
    {
        return persistSystemMessage(senderId, groupId, ImMessageContentValidator.VOTE_MESSAGE_TYPE,
                content, "vote-card-" + voteId, new FederatedVote(voteId, pollPayload));
    }

    @Transactional(value = "imTransactionManager", propagation = Propagation.MANDATORY, rollbackFor = Exception.class)
    public void sendFederatedTaskCard(ImGroupTask task, String content, List<Long> roster)
    {
        persistSystemMessage(task.getCreatorId(), task.getGroupId(), ImMessageContentValidator.TASK_MESSAGE_TYPE,
                content, "task-card-" + task.getId(), new FederatedTask(task, roster));
    }

    private sealed interface FederatedCard {}
    private record FederatedTask(ImGroupTask task, List<Long> roster) implements FederatedCard {}
    private record FederatedVote(long voteId, Map<String, Object> payload) implements FederatedCard {}

    private ImGroupMessageVO persistSystemMessage(Long senderId, Long groupId, int msgType, String content,
                                                  String clientMsgId, FederatedCard card)
    {
        if (senderId == null || groupId == null || groupId <= 0
                || clientMsgId == null || !CLIENT_MESSAGE_ID.matcher(clientMsgId.trim()).matches())
        {
            throw new ServiceException("系统消息参数不合法");
        }
        if (federation.isEnabled())
        {
            groupMapper.lockGroup(groupId);
        }
        ImGroupMember member = groupService.requireActiveMember(groupId, senderId);
        ImFederationStore.Room room = groupService.requireLocalGroupManagement(groupId);
        if (msgType == ImMessageContentValidator.PAT_MESSAGE_TYPE && Boolean.TRUE.equals(member.getMuted()))
        {
            throw new ServiceException("你已被禁言，无法拍一拍");
        }
        ImGroupMessage existing = messageMapper.selectByClientMessage(senderId, clientMsgId.trim());
        if (existing != null)
        {
            return ImGroupMessageVO.from(existing);
        }
        LocalDateTime now = LocalDateTime.now();
        ImGroupMessage message = new ImGroupMessage();
        message.setClientMsgId(clientMsgId.trim());
        message.setGroupId(groupId);
        message.setSenderId(senderId);
        message.setContent(content);
        message.setMsgType(msgType);
        message.setMentionJson("");
        message.setDelFlag("0");
        message.setSendTime(now);
        message.setUpdateTime(now);
        if (messageMapper.insertIdempotently(message) == 0)
        {
            ImGroupMessage duplicate = messageMapper.selectByClientMessage(senderId, clientMsgId.trim());
            return ImGroupMessageVO.from(duplicate != null ? duplicate : message);
        }
        if (room != null && !room.archived() && msgType == ImMessageContentValidator.PAT_MESSAGE_TYPE
                && federation.appendMessage(message))
        {
            return toView(message);
        }
        if (card instanceof FederatedTask task)
        {
            federation.appendTaskCreation(message, task.task(), task.roster());
            return toView(message);
        }
        if (card instanceof FederatedVote poll)
        {
            federation.appendPollCreation(message, poll.voteId(), poll.payload());
            return toView(message);
        }
        if (groupMapper.updateAfterMessage(groupId, message.getId(), now) != 1)
        {
            throw new ServiceException("群状态已变化，系统消息发送失败");
        }
        memberMapper.incrementUnreadExceptSender(groupId, senderId);
        memberMapper.updateSenderRead(groupId, senderId, message.getId());

        ImGroupMessageVO view = room == null ? ImGroupMessageVO.from(message) : toView(message);
        eventPublisher.publishEvent(new ImGroupMessageCreatedEvent(view, groupService.activeMemberIds(groupId)));
        return view;
    }

    /** 历史消息分页：本人入群水位之后的消息（id &gt; joinMessageId），返回旧→新阅读顺序。 */
    public ImHistoryWindow<ImGroupMessageVO> historyWindow(Long userId, Long groupId, int pageSize,
                                                             String cursor, Long anchorId)
    {
        return historyWindow(userId, groupId, pageSize, cursor, anchorId, false);
    }

    public ImHistoryWindow<ImGroupMessageVO> historyWindow(Long userId, Long groupId, int pageSize,
                                                             String cursor, Long anchorId, boolean mediaOnly)
    {
        ImGroupMember member = groupService.requireActiveMember(groupId, userId);
        ImFederationStore.Room room = federation.findRoom(groupId);
        return ImHistoryWindow.read(cursor, anchorId, pageSize,
                () -> visibleMessages(userId, groupId, member, room)
                        .in(mediaOnly, "msg_type", ImMessageContentValidator.IMAGE_MESSAGE_TYPE,
                                ImMessageContentValidator.VIDEO_MESSAGE_TYPE), messageMapper::selectList,
                rows -> toViews(rows, userId, groupId, member, room));
    }

    private QueryWrapper<ImGroupMessage> visibleMessages(Long userId, Long groupId, ImGroupMember member,
                                                          ImFederationStore.Room room)
    {
        QueryWrapper<ImGroupMessage> query = new QueryWrapper<ImGroupMessage>()
                .eq("group_id", groupId)
                .eq("del_flag", "0")
                .gt("id", member.getJoinMessageId())
                .and(visible -> visible.ne("sender_id", userId).or().eq("sender_hidden", false))
                .apply("""
                        NOT EXISTS (SELECT 1 FROM im_group_message_hidden h
                                     WHERE h.message_id = im_group_message.id AND h.user_id = {0})
                        """, userId);
        if (room != null)
        {
            query.apply("""
                    (sender_id = {0} OR NOT EXISTS (SELECT 1 FROM im_federation_message fm
                      WHERE fm.message_id = im_group_message.id AND fm.federation_id IS NULL))
                    """, userId);
        }
        return query;
    }

    public ImPageResult<ImGroupMessageVO> history(Long userId, Long groupId, long pageNum, long pageSize)
    {
        ImGroupMember member = groupService.requireActiveMember(groupId, userId);
        long safePageNum = Math.max(1, pageNum);
        long safePageSize = Math.min(MAX_PAGE_SIZE, Math.max(1, pageSize));
        ImFederationStore.Room room = federation.findRoom(groupId);
        QueryWrapper<ImGroupMessage> query = visibleMessages(userId, groupId, member, room);
        Page<ImGroupMessage> page = messageMapper.selectPage(new Page<>(safePageNum, safePageSize),
                query.orderByDesc("id"));

        List<ImGroupMessageVO> records = new ArrayList<>(toViews(page.getRecords(), userId, groupId, member, room));
        // 数据库取最新页，返回给页面时恢复为从旧到新的阅读顺序。
        Collections.reverse(records);
        return new ImPageResult<>(records, page.getTotal(), page.getCurrent(), page.getSize(),
                page.getCurrent() < page.getPages());
    }

    /** 搜索群聊/跨站私聊历史消息（倒序，支持关键词与 all/media/file/link/notice 分类筛选）。 */
    public ImPageResult<ImGroupMessageVO> search(Long userId, Long groupId, String keyword, String category,
                                                 long pageNum, long pageSize)
    {
        ImGroupMember member = groupService.requireActiveMember(groupId, userId);
        String trimmedKeyword = keyword == null ? "" : keyword.trim();
        String normalizedCategory = category == null ? "all" : category.trim().toLowerCase();
        long safePageNum = Math.max(1, pageNum);
        long safePageSize = Math.min(50, Math.max(1, pageSize));

        QueryWrapper<ImGroupMessage> query = new QueryWrapper<ImGroupMessage>()
                .eq("group_id", groupId)
                .eq("del_flag", "0")
                .ne("msg_type", ImMessageContentValidator.REVOKED_MESSAGE_TYPE)
                .gt("id", member.getJoinMessageId())
                .and(visible -> visible.ne("sender_id", userId).or().eq("sender_hidden", false))
                .apply("""
                        NOT EXISTS (SELECT 1 FROM im_group_message_hidden h
                                     WHERE h.message_id = im_group_message.id AND h.user_id = {0})
                        """, userId);

        ImFederationStore.Room room = federation.findRoom(groupId);
        if (room != null)
        {
            query.apply("""
                    (sender_id = {0} OR NOT EXISTS (SELECT 1 FROM im_federation_message fm
                      WHERE fm.message_id = im_group_message.id AND fm.federation_id IS NULL))
                    """, userId);
        }

        switch (normalizedCategory)
        {
            case "media" -> query.in("msg_type",
                    ImMessageContentValidator.IMAGE_MESSAGE_TYPE,
                    ImMessageContentValidator.VIDEO_MESSAGE_TYPE);
            case "file" -> query.eq("msg_type", ImMessageContentValidator.FILE_MESSAGE_TYPE);
            case "link" -> query.in("msg_type",
                            ImMessageContentValidator.TEXT_MESSAGE_TYPE,
                            ImMessageContentValidator.QUOTED_MESSAGE_TYPE)
                    .and(link -> link.like("content", "http://").or().like("content", "https://"));
            case "collaboration" -> query.in("msg_type", ImMessageContentValidator.TASK_MESSAGE_TYPE,
                    ImMessageContentValidator.VOTE_MESSAGE_TYPE);
            case "notice" -> query.eq("msg_type", ImMessageContentValidator.GROUP_NOTICE_MESSAGE_TYPE);
            default -> {
                // 全部分类
            }
        }
        if (!trimmedKeyword.isEmpty())
        {
            query.like("content", trimmedKeyword);
        }

        Page<ImGroupMessage> page = messageMapper.selectPage(new Page<>(safePageNum, safePageSize),
                query.orderByDesc("id"));
        List<ImGroupMessageVO> records = toViews(page.getRecords(), userId, groupId, member, room);
        return new ImPageResult<>(records, page.getTotal(), page.getCurrent(), page.getSize(),
                page.getCurrent() < page.getPages());
    }

    /** 群历史动态分页（msg_type=12，倒序返回最新动态，支持按分类筛选）。 */
    public ImPageResult<ImGroupMessageVO> activities(Long userId, Long groupId, String category,
                                                     long pageNum, long pageSize)
    {
        ImGroupMember member = groupService.requireActiveMember(groupId, userId);
        long safePageNum = Math.max(1, pageNum);
        long safePageSize = Math.min(MAX_PAGE_SIZE, Math.max(1, pageSize));
        QueryWrapper<ImGroupMessage> query = new QueryWrapper<ImGroupMessage>()
                .eq("group_id", groupId)
                .eq("del_flag", "0")
                .eq("msg_type", ImMessageContentValidator.GROUP_NOTICE_MESSAGE_TYPE)
                .gt("id", member.getJoinMessageId());
        if ("member".equalsIgnoreCase(category))
        {
            query.apply("JSON_UNQUOTE(JSON_EXTRACT(content, '$.action')) IN ('created','member_joined','member_left','member_removed')");
        }
        else if ("manage".equalsIgnoreCase(category))
        {
            query.apply("JSON_UNQUOTE(JSON_EXTRACT(content, '$.action')) IN ('announcement_updated','member_nickname_updated','member_muted','member_unmuted','admin_granted','admin_revoked','renamed','avatar_updated','owner_transferred','federation_enabled','federation_disabled','bot_updated')");
        }
        ImFederationStore.Room room = federation.findRoom(groupId);
        Page<ImGroupMessage> page = messageMapper.selectPage(new Page<>(safePageNum, safePageSize),
                query.orderByDesc("id"));
        List<ImGroupMessageVO> records = page.getRecords().stream()
                .map(room != null ? this::toView : ImGroupMessageVO::from)
                .toList();
        return new ImPageResult<>(records, page.getTotal(), page.getCurrent(), page.getSize(),
                page.getCurrent() < page.getPages());
    }

    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public void hideMessageForUser(Long userId, Long groupId, Long messageId)
    {
        if (messageId == null || messageId <= 0)
        {
            throw new ServiceException("消息ID不合法");
        }
        groupMapper.lockGroup(groupId);
        ImGroupMember member = groupService.requireActiveMember(groupId, userId);
        ImGroupMessage message = messageMapper.selectById(messageId);
        if (message == null || !"0".equals(message.getDelFlag())
                || !Objects.equals(message.getGroupId(), groupId)
                || message.getId() <= member.getJoinMessageId())
        {
            throw new ServiceException("消息不存在或无权访问");
        }
        boolean received = !Objects.equals(message.getSenderId(), userId);
        if (received && federation.findRoom(groupId) != null && messageMapper.isPendingFederated(messageId))
        {
            throw new ServiceException("消息不存在或无权访问");
        }
        int changed = received ? messageMapper.hideFromMember(messageId, userId)
                : messageMapper.hideFromSender(groupId, messageId, userId);
        if (changed > 0)
        {
            if (received && messageId > member.getLastReadMessageId())
            {
                long readThrough = Math.max(member.getJoinMessageId(), member.getLastReadMessageId());
                boolean hasVisibleMention = messageMapper.hasVisibleUnreadMention(groupId, userId, readThrough);
                memberMapper.decrementUnreadForHiddenMessage(groupId, userId, messageId, hasVisibleMention);
            }
            eventPublisher.publishEvent(new ImVisibilityChangedEvent(userId,
                    new ImVisibilityVO(null, groupId, messageId, true)));
        }
    }

    /** 批量查询自己发送的群消息回执，与消息分页大小使用同一上限。 */
    @Transactional(value = "imTransactionManager", readOnly = true)
    public List<ImGroupReadSummaryVO> readSummaries(Long userId, Long groupId, List<Long> messageIds)
    {
        if (messageIds == null || messageIds.isEmpty() || messageIds.size() > MAX_PAGE_SIZE
                || messageIds.stream().anyMatch(id -> id == null || id <= 0))
        {
            throw new ServiceException("消息ID列表不合法");
        }
        ImGroupMember sender = groupService.requireActiveMember(groupId, userId);
        List<ImGroupMessage> messages = messageMapper.selectList(new LambdaQueryWrapper<ImGroupMessage>()
                .select(ImGroupMessage::getId)
                .eq(ImGroupMessage::getGroupId, groupId)
                .eq(ImGroupMessage::getSenderId, userId)
                .eq(ImGroupMessage::getDelFlag, "0")
                .eq(ImGroupMessage::getSenderHidden, false)
                .gt(ImGroupMessage::getId, sender.getJoinMessageId())
                .notIn(ImGroupMessage::getMsgType, ImMessageContentValidator.REVOKED_MESSAGE_TYPE,
                        ImMessageContentValidator.PAT_MESSAGE_TYPE)
                .in(ImGroupMessage::getId, messageIds));
        if (messages.isEmpty())
        {
            return List.of();
        }
        List<ImGroupMember> recipients = memberMapper.selectRecipientWatermarks(groupId, userId);
        List<Long> visibleIds = messages.stream().map(ImGroupMessage::getId).toList();
        boolean hasRemote = recipients.stream().anyMatch(recipient -> ImFederationStore.isShadowId(recipient.getUserId()));
        Map<Long, Long> remote = hasRemote ? federation.remoteReadWatermarks(groupId) : Map.of();
        Map<Long, Long> sequences = hasRemote ? federation.confirmedSequences(groupId, visibleIds) : Map.of();
        return visibleIds.stream().map(id -> summarizeRead(id, sequences.get(id), recipients, remote)).toList();
    }

    /** 只有仍在群内且能看到原消息的发送者可以查看已读成员。 */
    @Transactional(value = "imTransactionManager", readOnly = true)
    public List<ImGroupReaderVO> readers(Long userId, Long groupId, Long messageId)
    {
        ImGroupMember sender = groupService.requireActiveMember(groupId, userId);
        ImGroupMessage message = messageMapper.selectById(messageId);
        if (message == null || !Objects.equals(groupId, message.getGroupId())
                || !Objects.equals(userId, message.getSenderId()) || !"0".equals(message.getDelFlag())
                || Boolean.TRUE.equals(message.getSenderHidden())
                || message.getId() <= sender.getJoinMessageId()
                || message.getMsgType() == ImMessageContentValidator.REVOKED_MESSAGE_TYPE
                || message.getMsgType() == ImMessageContentValidator.PAT_MESSAGE_TYPE)
        {
            throw new ServiceException("消息不存在或无法查看已读人员");
        }
        return memberMapper.selectReaders(groupId, userId, messageId);
    }

    private ImGroupReadSummaryVO summarizeRead(long messageId, Long federationSeq, List<ImGroupMember> recipients,
                                                Map<Long, Long> remote)
    {
        int recipientCount = 0;
        int readCount = 0;
        for (ImGroupMember recipient : recipients)
        {
            boolean remoteMember = ImFederationStore.isShadowId(recipient.getUserId());
            if (recipient.getJoinMessageId() < messageId && (!remoteMember || federationSeq != null))
            {
                recipientCount++;
                if (remoteMember
                        ? remote.getOrDefault(recipient.getUserId(), 0L) >= federationSeq
                        : recipient.getLastReadMessageId() >= messageId)
                {
                    readCount++;
                }
            }
        }
        return new ImGroupReadSummaryVO(messageId, readCount, recipientCount);
    }

    /** 清本人未读，提交后通知本次已读涉及的消息作者刷新回执。 */
    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public ImGroupReadAckVO markRead(Long userId, Long groupId)
    {
        // 先锁群行，避免清除刚在读取群最后消息之后新增的未读数。
        groupMapper.lockGroup(groupId);
        ImGroupMember member = groupService.requireActiveMember(groupId, userId);
        ImGroup group = groupMapper.selectById(member.getGroupId());
        long lastMessageId = group.getLastMessageId() == null ? 0L : group.getLastMessageId();
        memberMapper.markRead(groupId, userId, lastMessageId);
        eventPublisher.publishEvent(new ImUnreadChanged(userId));
        federation.appendReadReceipt(groupId, userId, member.getJoinMessageId(), lastMessageId);
        long previousMessageId = Math.max(member.getJoinMessageId(), member.getLastReadMessageId());
        LocalDateTime now = LocalDateTime.now();
        if (lastMessageId > previousMessageId)
        {
            List<Long> authors = messageMapper.selectReceiptAuthorIds(groupId, userId, previousMessageId, lastMessageId);
            if (!authors.isEmpty())
            {
                ImGroupEventVO event = new ImGroupEventVO();
                event.setGroupId(groupId);
                event.setAction(ImGroupEventVO.ACTION_MESSAGES_READ);
                event.setTime(now);
                eventPublisher.publishEvent(new ImGroupActionEvent(event, authors));
            }
        }
        return new ImGroupReadAckVO(groupId, Math.max(lastMessageId, previousMessageId), now);
    }

    /**
     * 撤回自己发送的群消息（2 分钟内）。按消息定位群并加锁后，重新读取最新消息及成员状态，
     * 改写 msg_type=4 后向可见成员推送。客户端按 msgId 覆盖为撤回态（与单聊同机制）。
     */
    @Transactional(value = "imTransactionManager", isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public ImGroupMessageVO revoke(Long userId, Long messageId)
    {
        if (userId == null)
        {
            throw new ServiceException("登录状态无效");
        }
        if (messageId == null || messageId <= 0)
        {
            throw new ServiceException("消息ID不合法");
        }
        Long groupId = groupMapper.lockGroupByMessageId(messageId);
        if (groupId == null)
        {
            throw new ServiceException("消息不存在或已删除");
        }
        ImGroupMessage message = messageMapper.selectById(messageId);
        if (message == null || !"0".equals(message.getDelFlag()) || Boolean.TRUE.equals(message.getSenderHidden()))
        {
            throw new ServiceException("消息不存在或已删除");
        }
        if (!Objects.equals(message.getSenderId(), userId))
        {
            throw new ServiceException("只能撤回自己发送的消息");
        }
        // 群已解散/本人已退群后不允许再操作
        ImGroupMember member = groupService.requireActiveMember(groupId, userId);
        if (messageId <= member.getJoinMessageId())
        {
            throw new ServiceException("消息不存在或无权访问");
        }
        if (message.getMsgType() == ImMessageContentValidator.REVOKED_MESSAGE_TYPE)
        {
            throw new ServiceException("消息已被撤回");
        }
        if (message.getSendTime().isBefore(LocalDateTime.now().minusMinutes(REVOKE_WINDOW_MINUTES)))
        {
            throw new ServiceException("发送超过 2 分钟的消息不能撤回");
        }
        ImFederationStore.Room room = federation.findRoom(groupId);
        if (room != null && room.isReadOnly())
        {
            throw new ServiceException("该联邦群已归档，只能查看历史消息");
        }
        if (room != null && !room.archived() && federation.appendRedaction(message))
        {
            return toView(message);
        }
        if (messageMapper.revokeMessage(messageId) != 1)
        {
            throw new ServiceException("消息已被撤回");
        }
        message.setMsgType(ImMessageContentValidator.REVOKED_MESSAGE_TYPE);
        message.setContent("");
        message.setMentionJson("");
        message.setUpdateTime(LocalDateTime.now());
        ImGroupMessageVO view = room == null ? ImGroupMessageVO.from(message) : toView(message);
        List<Long> visibleMembers = messageMapper.selectVisibleMemberIds(groupId, messageId);
        eventPublisher.publishEvent(new ImGroupMessageCreatedEvent(view, visibleMembers));
        return view;
    }

    /** 每次按 id 重新校验当前可见性并补齐联邦确认状态。 */
    public ImGroupMessageVO visibleToBot(long userId, long groupId, long messageId)
    {
        ImGroupMember member = groupService.requireActiveMember(groupId, userId);
        if (Boolean.TRUE.equals(member.getMuted())) return null;
        var row = messageMapper.selectVisibleMessage(groupId, messageId, userId, member.getJoinMessageId());
        return row == null || row.getMsgType() == ImMessageContentValidator.REVOKED_MESSAGE_TYPE ? null : toView(row);
    }

    /** 展示已完成可见性校验的消息，含提及修正和联邦信息。 */
    public ImGroupMessageVO view(ImGroupMessage message)
    {
        return toView(message);
    }

    private ImGroupMessageVO toView(ImGroupMessage message)
    {
        return toView(message, true, new HashMap<>());
    }

    private List<ImGroupMessageVO> toViews(List<ImGroupMessage> messages, Long userId, Long groupId,
                                            ImGroupMember member, ImFederationStore.Room room)
    {
        Map<Long, Map<Long, String>> remarksBySender = new HashMap<>();
        List<ImGroupMessageVO> views = messages.stream()
                .map(message -> toView(message, room != null, remarksBySender)).toList();
        // 原消息可能不在当前页。沿用历史可见范围，一次查询整页的引用，避免按昵称猜测身份。
        Map<Long, List<ImGroupMessageVO>> replies = new HashMap<>();
        for (ImGroupMessageVO view : views)
        {
            if (!Objects.equals(view.getMsgType(), ImMessageContentValidator.QUOTED_MESSAGE_TYPE)) continue;
            try
            {
                long id = contentValidator.extractQuoteId(view.getContent());
                if (id > 0) replies.computeIfAbsent(id, key -> new ArrayList<>()).add(view);
            }
            catch (ServiceException ignored)
            {
                // 旧消息缺少有效引用时保留原快照。
            }
        }
        if (!replies.isEmpty())
        {
            var query = visibleMessages(userId, groupId, member, room).select("id", "sender_id")
                    .in("id", replies.keySet()).ne("msg_type", ImMessageContentValidator.REVOKED_MESSAGE_TYPE);
            for (ImGroupMessage source : messageMapper.selectList(query))
            {
                replies.getOrDefault(source.getId(), List.of()).forEach(reply -> reply.setQuoteSenderId(source.getSenderId()));
            }
        }
        return views;
    }

    private ImGroupMessageVO toView(ImGroupMessage message, boolean decorate, Map<Long, Map<Long, String>> remarksBySender)
    {
        ImGroupMessageVO view = ImGroupMessageVO.from(message);
        ImGroupMentionText.Result normalized = ImGroupMentionText.recoverLegacyContent(
                view.getContent(), view.getMsgType(), view.getMentionList(), view.getSenderId(),
                remarksBySender, userMapper, contentValidator);
        view.setContent(normalized.text());
        view.setMentionList(normalized.mentions());
        if (decorate) federation.decorateMessage(view);
        return view;
    }

    private static List<Long> mentionIds(SendGroupMessageRequest request)
    {
        List<Long> ids = request.getMentionUserIds();
        List<MentionRange> ranges = request.getMentionRanges();
        if (ranges == null || ranges.isEmpty()) return ids;
        if (ranges.size() > MAX_MENTION_RANGES) throw new ServiceException("消息提及次数过多");
        List<Long> result = ids == null ? new ArrayList<>() : new ArrayList<>(ids);
        ranges.stream().filter(Objects::nonNull).map(MentionRange::userId).forEach(result::add);
        return result;
    }

    private static List<ImMentionVO> keepSnapshotNames(List<ImMentionVO> mentions, List<ImMentionVO> existing)
    {
        Map<Long, String> names = new HashMap<>();
        existing.forEach(item -> { if (item.getNickName() != null) names.putIfAbsent(item.getUserId(), item.getNickName()); });
        return mentions.stream().map(item -> new ImMentionVO(item.getUserId(),
                names.getOrDefault(item.getUserId(), item.getNickName()))).toList();
    }

    private void validateSendRequest(Long senderId, SendGroupMessageRequest request)
    {
        if (senderId == null)
        {
            throw new ServiceException("登录状态无效");
        }
        if (request == null || request.getGroupId() == null || request.getGroupId() <= 0)
        {
            throw new ServiceException("群ID不合法");
        }
        request.setMsgType(contentValidator.normalizeMsgType(request.getMsgType()));
        contentValidator.normalizeGroupContent(request.getContent(), request.getMsgType());
        contentValidator.validateMessageType(request.getMsgType(), request.getContent().strip());
        if (request.getClientMsgId() == null
                || !CLIENT_MESSAGE_ID.matcher(request.getClientMsgId().trim()).matches())
        {
            throw new ServiceException("客户端消息ID格式不正确");
        }
    }

    /** 引用的原消息必须存在、未删除、同群、未被撤回且在本人的入群水位之后（看不到的消息不能引用）。 */
    private ImGroupMessage validateQuoteTarget(Long senderId, Long groupId, Long joinMessageId, String content)
    {
        long quoteId = contentValidator.extractQuoteId(content);
        ImGroupMessage quoted = messageMapper.selectById(quoteId);
        if (quoted == null || !"0".equals(quoted.getDelFlag())
                || !Objects.equals(quoted.getGroupId(), groupId)
                || (Objects.equals(quoted.getSenderId(), senderId) && Boolean.TRUE.equals(quoted.getSenderHidden()))
                || quoted.getId() <= joinMessageId || messageMapper.isHiddenFromMember(quoteId, senderId))
        {
            throw new ServiceException("引用的消息不存在");
        }
        if (quoted.getMsgType() == ImMessageContentValidator.REVOKED_MESSAGE_TYPE)
        {
            throw new ServiceException("引用的消息已被撤回");
        }
        if (federation.findRoom(groupId) != null && messageMapper.isPendingFederated(quoteId))
        {
            throw new ServiceException("引用的消息还在等待联邦确认");
        }
        return quoted;
    }

    private void assertSameIdempotentRequest(ImGroupMessage existing, Long groupId, String content,
                                             ImGroupMentionText.Result normalized, Integer msgType)
    {
        if (Boolean.TRUE.equals(existing.getSenderHidden()))
        {
            throw new ServiceException("消息已删除");
        }
        List<MentionRange> savedRanges = mentionRangesOf(ImMentionCodec.parse(existing.getMentionJson()));
        List<MentionRange> incomingRanges = mentionRangesOf(normalized.mentions());
        if (!Objects.equals(existing.getGroupId(), groupId)
                || !Objects.equals(existing.getMsgType(), msgType)
                || (!contentValidator.matchesSendContent(msgType, normalized.text(), existing.getContent())
                        && !contentValidator.matchesSendContent(msgType, content, existing.getContent()))
                // 提及按用户ID集合比较（昵称是服务端快照，重放间可能漂移；顺序不同也算同一请求）
                || !Objects.equals(mentionUserIdSet(existing.getMentionJson()), mentionUserIdSetOf(normalized.mentions()))
                || (!savedRanges.isEmpty() && !incomingRanges.isEmpty() && !savedRanges.equals(incomingRanges)))
        {
            throw new ServiceException("客户端消息ID已被其他消息使用");
        }
    }

    private static List<MentionRange> mentionRangesOf(List<ImMentionVO> mentions)
    {
        return mentions.stream().filter(item -> item.getStart() != null && item.getEnd() != null)
                .map(item -> new MentionRange(item.getUserId(), item.getStart(), item.getEnd())).toList();
    }

    /**
     * @提及权威解析（发消息链路共用）：
     * 含 -1 时要求群主/管理员（@所有人），映射为哨兵提及；个人 id 批量查在群成员快照昵称，
     * 非在群成员（挑选后被踢/退群）与发送者本人静默剔除；去重保序。
     */
    private List<ImMentionVO> resolveMentions(Long groupId, Long senderId, ImGroupMember sender,
                                              List<Long> mentionUserIds)
    {
        if (mentionUserIds == null || mentionUserIds.isEmpty())
        {
            return List.of();
        }
        List<Long> distinctIds = new ArrayList<>(
                mentionUserIds.stream().filter(Objects::nonNull).distinct().toList());
        // DTO 上无长度约束且 WS 通道不走 @Valid：超过群成员上限的提及必然非法，防超长 IN 查询
        if (distinctIds.size() > MAX_MENTIONS)
        {
            throw new ServiceException("单条消息最多提及" + MAX_MENTIONS + "人");
        }
        boolean mentionAll = distinctIds.remove(ImMentionVO.ALL_USER_ID);
        boolean mentionBot = distinctIds.remove(ImGroupBotService.BOT_USER_ID);
        Long globalBotUid = globalBotService != null ? globalBotService.getBotUserId() : null;
        if (globalBotUid != null && distinctIds.remove(globalBotUid))
        {
            mentionBot = true;
        }
        if (mentionAll && sender.getRole() != null
                && sender.getRole() > ImGroupMember.ROLE_ADMIN)
        {
            throw new ServiceException("仅群主和管理员可以@所有人");
        }
        List<Long> memberIds = distinctIds.stream().filter(id -> !id.equals(senderId)).toList();
        List<ImMentionVO> mentions = new ArrayList<>();
        if (mentionAll)
        {
            mentions.add(ImMentionVO.ofAll());
        }
        if (mentionBot && groupBotService != null && groupBotService.isEnabledForGroup(groupId))
        {
            mentions.add(new ImMentionVO(ImGroupBotService.BOT_USER_ID, groupBotService.resolveBotName(groupId)));
        }
        if (!memberIds.isEmpty())
        {
            mentions.addAll(memberMapper.selectActiveMentionViews(groupId, memberIds));
        }
        return mentions;
    }

    private static Set<Long> mentionUserIdSet(String mentionJson)
    {
        return ImMentionCodec.parse(mentionJson).stream()
                .map(ImMentionVO::getUserId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
    }

    private static Set<Long> mentionUserIdSetOf(List<ImMentionVO> mentions)
    {
        return mentions.stream()
                .map(ImMentionVO::getUserId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
    }
}
