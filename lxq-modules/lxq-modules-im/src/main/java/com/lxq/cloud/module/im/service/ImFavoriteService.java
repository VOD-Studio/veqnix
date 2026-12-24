package com.lxq.cloud.module.im.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lxq.cloud.module.im.dto.CreateImFavoriteRequest;
import com.lxq.cloud.module.im.entity.ImMessage;
import com.lxq.cloud.module.im.entity.ImMessageFavorite;
import com.lxq.cloud.module.im.group.entity.ImGroupMember;
import com.lxq.cloud.module.im.group.entity.ImGroupMessage;
import com.lxq.cloud.module.im.group.mapper.ImGroupMapper;
import com.lxq.cloud.module.im.group.mapper.ImGroupMessageMapper;
import com.lxq.cloud.module.im.group.service.ImGroupService;
import com.lxq.cloud.module.im.mapper.ImMessageFavoriteMapper;
import com.lxq.cloud.module.im.mapper.ImMessageMapper;
import com.lxq.cloud.module.im.mapper.ImUserMapper;
import com.lxq.cloud.module.im.vo.ImMessageFavoriteVO;
import com.lxq.cloud.module.im.vo.ImPageResult;
import com.lxq.cloud.module.im.vo.ImUserVO;
import com.lxq.common.core.exception.ServiceException;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

@Service
@RequiredArgsConstructor
public class ImFavoriteService
{
    private static final int DIRECT = 1;
    private static final int GROUP = 2;
    private static final int MAX_FAVORITES = 500;
    private static final int MAX_PAGE_SIZE = 50;
    private static final int MAX_KEYWORD_LENGTH = 50;

    private final ImMessageFavoriteMapper favoriteMapper;
    private final ImMessageMapper messageMapper;
    private final ImGroupService groupService;
    private final ImGroupMapper groupMapper;
    private final ImGroupMessageMapper groupMessageMapper;
    private final ImUserMapper userMapper;

    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public ImMessageFavoriteVO add(Long userId, CreateImFavoriteRequest request)
    {
        if (request == null || !positiveId(request.getMessageId()))
        {
            throw unavailable();
        }
        requireSourceType(request.getSourceType());
        int sourceType = request.getSourceType();
        Long messageId = request.getMessageId();

        // 锁现有账号行（不是收藏行），首条普通查询前串行化同账号的所有新增，包括不同消息。
        if (favoriteMapper.lockAccount(userId) == null)
        {
            throw new ServiceException("登录状态无效");
        }
        // 群内隐藏、退出等同样先锁群行。必须在建立一致性快照前取得群锁，避免读到等待前的成员状态。
        if (sourceType == GROUP && positiveId(request.getGroupId()))
        {
            groupMapper.lockGroup(request.getGroupId());
        }
        ImMessageFavorite existing = favoriteMapper.selectBySource(userId, sourceType, messageId);
        if (existing != null)
        {
            return ImMessageFavoriteVO.from(existing);
        }
        if (favoriteMapper.countByUser(userId) >= MAX_FAVORITES)
        {
            throw new ServiceException("收藏已达 500 条，请先清理");
        }

        ImMessageFavorite favorite = new ImMessageFavorite();
        favorite.setUserId(userId);
        favorite.setSourceType(sourceType);
        if (sourceType == DIRECT)
        {
            snapshotDirect(favorite, userId, request.getConversationId(), messageId);
        }
        else
        {
            snapshotGroup(favorite, userId, request.getGroupId(), messageId);
        }
        ImUserVO sender = userMapper.selectAvailableUserById(favorite.getSenderId());
        favorite.setSenderName(displayName(sender));
        favorite.setSenderAvatar(sender == null ? "" : Objects.toString(sender.getAvatar(), ""));
        if (sourceType == DIRECT)
        {
            ImUserVO peer = favorite.getPeerUserId().equals(favorite.getSenderId()) ? sender
                    : userMapper.selectAvailableUserById(favorite.getPeerUserId());
            favorite.setConversationName(displayName(peer));
        }
        favorite.setCreateTime(LocalDateTime.now().truncatedTo(ChronoUnit.MILLIS));
        try
        {
            favoriteMapper.insert(favorite);
        }
        catch (DuplicateKeyException ex)
        {
            ImMessageFavorite winner = favoriteMapper.selectCurrentBySource(userId, sourceType, messageId);
            if (winner == null)
            {
                throw ex;
            }
            return ImMessageFavoriteVO.from(winner);
        }
        return ImMessageFavoriteVO.from(favorite);
    }

    @Transactional(value = "imTransactionManager", readOnly = true)
    public ImPageResult<ImMessageFavoriteVO> list(Long userId, long pageNum, long pageSize, String keyword,
            Integer sourceType)
    {
        if (sourceType != null)
        {
            requireSourceType(sourceType);
        }
        Page<ImMessageFavorite> page = favoriteMapper.selectFavoritePage(
                new Page<>(Math.max(1, pageNum), Math.min(MAX_PAGE_SIZE, Math.max(1, pageSize))),
                userId, searchKeyword(keyword), sourceType);
        return new ImPageResult<>(page.getRecords().stream().map(ImMessageFavoriteVO::from).toList(),
                page.getTotal(), page.getCurrent(), page.getSize(), page.getCurrent() < page.getPages());
    }

    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public void delete(Long userId, Long id)
    {
        if (!positiveId(id) || favoriteMapper.deleteOwned(userId, id) == 0)
        {
            throw new ServiceException("收藏不存在");
        }
    }

    private void snapshotDirect(ImMessageFavorite favorite, Long userId, Long conversationId, Long messageId)
    {
        if (!positiveId(conversationId))
        {
            throw unavailable();
        }
        Long peerId = favoriteMapper.selectVisiblePeer(userId, conversationId);
        if (peerId == null)
        {
            throw unavailable();
        }
        ImMessage message = messageMapper.selectById(messageId);
        if (message == null || !conversationId.equals(message.getConversationId()) || !"0".equals(message.getDelFlag()))
        {
            throw unavailable();
        }
        boolean sender = userId.equals(message.getSenderId()) && peerId.equals(message.getReceiverId());
        boolean receiver = userId.equals(message.getReceiverId()) && peerId.equals(message.getSenderId());
        if (!(sender || receiver) || (sender && Boolean.TRUE.equals(message.getSenderHidden()))
                || (receiver && Boolean.TRUE.equals(message.getReceiverHidden())))
        {
            throw unavailable();
        }
        favorite.setConversationId(message.getConversationId());
        favorite.setPeerUserId(peerId);
        snapshotMessage(favorite, message.getId(), message.getMsgType(), message.getContent(), message.getSenderId(),
                message.getSendTime());
    }

    private void snapshotGroup(ImMessageFavorite favorite, Long userId, Long groupId, Long messageId)
    {
        ImGroupMember member = groupService.requireActiveMember(groupId, userId);
        long joinMessageId = member.getJoinMessageId();
        if (messageId <= joinMessageId)
        {
            throw unavailable();
        }
        ImGroupMessage message = groupMessageMapper.selectVisibleMessage(groupId, messageId, userId, joinMessageId);
        if (message == null)
        {
            throw unavailable();
        }
        snapshotMessage(favorite, message.getId(), message.getMsgType(), message.getContent(), message.getSenderId(),
                message.getSendTime());
        favorite.setGroupId(message.getGroupId());
        favorite.setConversationName(groupMapper.selectById(groupId).getGroupName());
    }

    private static void snapshotMessage(ImMessageFavorite favorite, Long messageId, Integer msgType, String content,
            Long senderId, LocalDateTime sendTime)
    {
        boolean allowed = switch (msgType == null ? 0 : msgType)
        {
            case 1, 2, 3, 5, 6, 7, 9 -> true;
            default -> false;
        };
        if (!allowed)
        {
            throw unavailable();
        }
        favorite.setMessageId(messageId);
        favorite.setMsgType(msgType);
        favorite.setContent(content);
        favorite.setSenderId(senderId);
        favorite.setSendTime(sendTime);
    }

    private static String displayName(ImUserVO user)
    {
        if (user == null)
        {
            return "";
        }
        String nickname = user.getNickName();
        return nickname == null || nickname.isBlank() ? user.getUserName() : nickname;
    }

    private static String searchKeyword(String keyword)
    {
        if (keyword == null || keyword.isBlank())
        {
            return null;
        }
        String value = keyword.strip();
        if (value.length() > MAX_KEYWORD_LENGTH)
        {
            throw new ServiceException("搜索关键词不能超过50个字符");
        }
        return value.replace("!", "!!").replace("%", "!%").replace("_", "!_");
    }

    private static void requireSourceType(Integer sourceType)
    {
        if (sourceType == null || (sourceType != DIRECT && sourceType != GROUP))
        {
            throw new ServiceException("收藏来源类型不合法");
        }
    }

    private static boolean positiveId(Long id)
    {
        return id != null && id > 0;
    }

    private static ServiceException unavailable()
    {
        return new ServiceException("消息不可收藏");
    }
}
