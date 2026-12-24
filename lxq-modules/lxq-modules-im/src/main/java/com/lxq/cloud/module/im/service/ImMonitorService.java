package com.lxq.cloud.module.im.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lxq.cloud.module.im.group.service.ImMentionCodec;
import com.lxq.cloud.module.im.mapper.ImMonitorMapper;
import com.lxq.cloud.module.im.vo.ImMonitorConversationVO;
import com.lxq.cloud.module.im.vo.ImMonitorGroupVO;
import com.lxq.cloud.module.im.vo.ImMonitorMessageVO;
import com.lxq.cloud.module.im.vo.ImMonitorUserVO;
import com.lxq.cloud.module.im.vo.ImPageResult;
import com.lxq.common.core.exception.ServiceException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

/**
 * 管理端聊天审计查询服务（仅供 ImMonitorController 权限校验后调用）。
 *
 * @author lxq
 */
@Service
@RequiredArgsConstructor
public class ImMonitorService
{
    private static final int TEXT_MESSAGE_TYPE = 1;
    private static final int IMAGE_MESSAGE_TYPE = 2;
    private static final int VOICE_MESSAGE_TYPE = 3;
    private static final int VIDEO_MESSAGE_TYPE = 6;
    private static final int GAME_INVITE_MESSAGE_TYPE = 7;
    private static final int PAT_MESSAGE_TYPE = 8;
    private static final int FILE_MESSAGE_TYPE = ImMessageContentValidator.FILE_MESSAGE_TYPE;
    private static final int MAX_PAGE_SIZE = 100;
    private static final int PREVIEW_MAX_LENGTH = 30;

    private final ImMonitorMapper monitorMapper;
    private final ImOnlineService onlineService;

    /** 用户审计卡片分页：关键词匹配账号/昵称，附在线状态与 IM 活跃统计。 */
    public ImPageResult<ImMonitorUserVO> users(String keyword, long pageNum, long pageSize)
    {
        Page<ImMonitorUserVO> page = monitorMapper.selectUserPage(
                safePage(pageNum, pageSize), normalizeKeyword(keyword));
        Set<Long> onlineIds = onlineService.onlineUserIds(
                page.getRecords().stream().map(ImMonitorUserVO::getUserId).toList());
        page.getRecords().forEach(user ->
        {
            user.setNickName(displayName(user.getNickName(), user.getUserId()));
            user.setOnline(onlineIds.contains(user.getUserId()));
        });
        return new ImPageResult<>(page.getRecords(), page.getTotal(), page.getCurrent(), page.getSize(),
                page.getCurrent() < page.getPages());
    }

    /**
     * 会话分页：userId 可选过滤该用户参与的会话；关键词匹配任一方昵称/账号，
     * 时间区间按最后活跃时间过滤。
     */
    public ImPageResult<ImMonitorConversationVO> conversations(Long userId, String keyword,
                                                               LocalDateTime beginTime, LocalDateTime endTime,
                                                               long pageNum, long pageSize)
    {
        Page<ImMonitorConversationVO> page = monitorMapper.selectConversationPage(
                safePage(pageNum, pageSize), userId, normalizeKeyword(keyword), beginTime, endTime);
        page.getRecords().forEach(this::fillDisplayFields);
        return new ImPageResult<>(page.getRecords(), page.getTotal(), page.getCurrent(), page.getSize(),
                page.getCurrent() < page.getPages());
    }

    /** 会话消息分页（DESC，第 1 页为最新一页）。 */
    public ImPageResult<ImMonitorMessageVO> messages(Long conversationId, long pageNum, long pageSize)
    {
        if (conversationId == null || conversationId <= 0)
        {
            throw new ServiceException("会话ID不合法");
        }
        Page<ImMonitorMessageVO> page = monitorMapper.selectMessagePage(
                safePage(pageNum, pageSize), conversationId);
        page.getRecords().forEach(message ->
        {
            message.setSenderNickName(displayName(message.getSenderNickName(), message.getSenderId()));
        });
        return new ImPageResult<>(page.getRecords(), page.getTotal(), page.getCurrent(), page.getSize(),
                page.getCurrent() < page.getPages());
    }

    /** 群聊审计分页：keyword 匹配群名/群主昵称/群主账号，时间区间按最后活跃过滤。 */
    public ImPageResult<ImMonitorGroupVO> groups(String keyword, LocalDateTime beginTime, LocalDateTime endTime,
                                                 long pageNum, long pageSize)
    {
        Page<ImMonitorGroupVO> page = monitorMapper.selectGroupPage(
                safePage(pageNum, pageSize), normalizeKeyword(keyword), beginTime, endTime);
        page.getRecords().forEach(group ->
        {
            group.setOwnerNickName(displayName(group.getOwnerNickName(), group.getOwnerId()));
            group.setLastMessageContent(preview(group.getLastMessageType(), group.getLastMessageContent()));
            // GROUP_CONCAT 原始串拆成默认九宫格头像数据源（与门户会话列表同策略），拆完清空不出参
            group.setMemberAvatarList(splitMemberAvatars(group.getMemberAvatars()));
            group.setMemberAvatars(null);
        });
        return new ImPageResult<>(page.getRecords(), page.getTotal(), page.getCurrent(), page.getSize(),
                page.getCurrent() < page.getPages());
    }

    /** 群消息审计分页（DESC，第 1 页为最新一页；管理员视角不带入群水位）。 */
    public ImPageResult<ImMonitorMessageVO> groupMessages(Long groupId, long pageNum, long pageSize)
    {
        if (groupId == null || groupId <= 0)
        {
            throw new ServiceException("群ID不合法");
        }
        Page<ImMonitorMessageVO> page = monitorMapper.selectGroupMessagePage(
                safePage(pageNum, pageSize), groupId);
        page.getRecords().forEach(message ->
        {
            message.setSenderNickName(displayName(message.getSenderNickName(), message.getSenderId()));
            // mention_json 解析成快照列表供审计页高亮，解析后清空原始串不出参
            message.setMentionList(ImMentionCodec.parse(message.getMentionJson()));
            message.setMentionJson(null);
        });
        return new ImPageResult<>(page.getRecords(), page.getTotal(), page.getCurrent(), page.getSize(),
                page.getCurrent() < page.getPages());
    }

    /** 已注销用户 JOIN 不到昵称时兜底展示，避免前端出现空白。 */
    private void fillDisplayFields(ImMonitorConversationVO conversation)
    {
        conversation.setUserANickName(displayName(conversation.getUserANickName(), conversation.getUserAId()));
        conversation.setUserBNickName(displayName(conversation.getUserBNickName(), conversation.getUserBId()));
        conversation.setLastMessageContent(preview(conversation.getLastMessageType(),
                conversation.getLastMessageContent()));
    }

    private String preview(Integer msgType, String content)
    {
        if (msgType == null)
        {
            return "";
        }
        return switch (msgType)
        {
            case IMAGE_MESSAGE_TYPE -> "[图片]";
            case VOICE_MESSAGE_TYPE -> "[语音]";
            case VIDEO_MESSAGE_TYPE -> "[视频]";
            case GAME_INVITE_MESSAGE_TYPE -> "[游戏邀请]";
            case PAT_MESSAGE_TYPE -> "[拍一拍]";
            case FILE_MESSAGE_TYPE -> "[文件]";
            case TEXT_MESSAGE_TYPE ->
            {
                if (content == null || content.isBlank())
                {
                    yield "";
                }
                String text = content.strip();
                yield text.length() <= PREVIEW_MAX_LENGTH ? text : text.substring(0, PREVIEW_MAX_LENGTH) + "…";
            }
            default -> "";
        };
    }

    private String displayName(String nickName, Long userId)
    {
        if (nickName != null && !nickName.isBlank())
        {
            return nickName;
        }
        return "用户" + userId;
    }

    /** 逗号串拆成员头像：去空白项、上限 9 个（与 SQL SUBSTRING_INDEX 双保险）。 */
    private List<String> splitMemberAvatars(String raw)
    {
        if (raw == null || raw.isBlank())
        {
            return List.of();
        }
        return Arrays.stream(raw.split(","))
                .map(String::trim)
                .filter(value -> !value.isEmpty())
                .limit(9)
                .toList();
    }

    private <T> Page<T> safePage(long pageNum, long pageSize)
    {
        return new Page<>(Math.max(1, pageNum), Math.min(MAX_PAGE_SIZE, Math.max(1, pageSize)));
    }

    private String normalizeKeyword(String keyword)
    {
        if (keyword == null)
        {
            return null;
        }
        String value = keyword.trim();
        if (value.length() > 30)
        {
            throw new ServiceException("搜索关键词不能超过30个字符");
        }
        return value.isEmpty() ? null : value;
    }
}
