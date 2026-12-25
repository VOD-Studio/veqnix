package com.lxq.cloud.module.im.service;

import com.lxq.cloud.module.im.federation.ImFederationStore;
import com.lxq.cloud.module.im.group.service.ImGroupBotService;
import com.lxq.cloud.module.im.mapper.ImMessageSearchMapper;
import com.lxq.cloud.module.im.vo.ImSearchHitVO;
import com.lxq.cloud.module.im.vo.ImSearchPageVO;
import com.lxq.common.core.exception.ServiceException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.DateTimeException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 一次搜索本人全部单聊和群聊的消息，供 App 的统一搜索使用。 */
@Service
@RequiredArgsConstructor
public class ImMessageSearchService
{
    private static final int MAX_KEYWORD_LENGTH = 50;
    private static final int MAX_PAGE_SIZE = 50;
    /** 时间精确到毫秒，d 为单聊、g 为群聊 */
    private static final Pattern CURSOR = Pattern.compile("(\\d{17})([dg])(\\d{1,18})");
    private static final DateTimeFormatter CURSOR_TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS");
    /** 同一毫秒内单聊排在群聊前，再按 id 倒序 */
    private static final Comparator<ImSearchHitVO> NEWEST_FIRST = Comparator
            .comparing(ImSearchHitVO::getSendTime, Comparator.reverseOrder())
            .thenComparing(hit -> hit.getGroupId() != null)
            .thenComparing(ImSearchHitVO::getMsgId, Comparator.reverseOrder());

    private final ImMessageSearchMapper searchMapper;
    private final ImFederationStore federation;

    public ImSearchPageVO search(Long userId, String keyword, int pageSize, String before)
    {
        if (userId == null)
        {
            throw new ServiceException("登录状态无效");
        }
        String pattern = likePattern(keyword);
        int size = Math.max(1, Math.min(MAX_PAGE_SIZE, pageSize));
        Position position = Position.parse(before);

        List<ImSearchHitVO> hits = new ArrayList<>(searchMapper.searchDirect(
                userId, pattern, position.sendTime(), position.directId(), size + 1));
        hits.addAll(searchMapper.searchGroups(userId, pattern, position.sendTime(), position.groupId(), size + 1));
        hits.sort(NEWEST_FIRST);
        boolean hasMore = hits.size() > size;
        List<ImSearchHitVO> records = hasMore ? List.copyOf(hits.subList(0, size)) : hits;
        describe(userId, records);
        return new ImSearchPageVO(records, hasMore, hasMore ? cursorOf(records.get(size - 1)) : null);
    }

    /** 跨站私聊在库里是只有两人的群，名称和头像取对方的；群机器人没有用户资料。 */
    private void describe(Long userId, List<ImSearchHitVO> records)
    {
        Map<Long, Optional<ImFederationStore.DirectPeer>> peers = new HashMap<>();
        for (ImSearchHitVO hit : records)
        {
            if (hit.getGroupId() == null)
            {
                continue;
            }
            if (ImGroupBotService.isBotUserId(hit.getSenderId()))
            {
                hit.setSenderName("群机器人");
            }
            peers.computeIfAbsent(hit.getGroupId(), groupId -> directPeer(userId, groupId)).ifPresent(peer ->
            {
                hit.setConversationName(peer.effectiveName());
                hit.setConversationAvatar(peer.avatar());
            });
        }
    }

    private Optional<ImFederationStore.DirectPeer> directPeer(Long userId, Long groupId)
    {
        ImFederationStore.Room room = federation.findRoom(groupId);
        return room != null && room.isDirect() ? Optional.ofNullable(federation.directPeer(groupId, userId)) : Optional.empty();
    }

    private static String likePattern(String keyword)
    {
        String value = keyword == null ? "" : keyword.strip();
        if (value.isEmpty())
        {
            throw new ServiceException("请输入要搜索的内容");
        }
        if (value.length() > MAX_KEYWORD_LENGTH)
        {
            throw new ServiceException("搜索关键词不能超过" + MAX_KEYWORD_LENGTH + "个字符");
        }
        return value.replace("!", "!!").replace("%", "!%").replace("_", "!_");
    }

    private static String cursorOf(ImSearchHitVO last)
    {
        return last.getSendTime().format(CURSOR_TIME) + (last.getGroupId() == null ? "d" : "g") + last.getMsgId();
    }

    /** 从哪里继续：各来源在 sendTime 这一毫秒内只返回小于对应 id 的消息。 */
    private record Position(LocalDateTime sendTime, Long directId, Long groupId)
    {
        static Position parse(String cursor)
        {
            if (cursor == null || cursor.isBlank())
            {
                return new Position(null, null, null);
            }
            Matcher matcher = CURSOR.matcher(cursor.strip());
            if (!matcher.matches())
            {
                throw new ServiceException("无效的搜索位置");
            }
            try
            {
                LocalDateTime time = LocalDateTime.parse(matcher.group(1), CURSOR_TIME);
                long id = Long.parseLong(matcher.group(3));
                // 停在单聊时同一毫秒的群消息都还没返回，停在群聊时同一毫秒的单聊已全部返回。
                return "d".equals(matcher.group(2))
                        ? new Position(time, id, Long.MAX_VALUE) : new Position(time, 0L, id);
            }
            catch (DateTimeException invalid)
            {
                throw new ServiceException("无效的搜索位置");
            }
        }
    }
}
