package com.lxq.cloud.module.im.group.service;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.lxq.cloud.module.im.group.dto.SendGroupMessageRequest.MentionRange;
import com.lxq.cloud.module.im.group.vo.ImMentionVO;
import com.lxq.cloud.module.im.mapper.ImUserMapper;
import com.lxq.cloud.module.im.service.ImMessageContentValidator;
import com.lxq.common.core.exception.ServiceException;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** 将正文中的提及转换为公开称呼，并按目标用户记录可重复的正文区间。 */
final class ImGroupMentionText
{
    record Result(String text, List<ImMentionVO> mentions) {}

    private record Occurrence(int start, int end, ImMentionVO mention) {}

    private ImGroupMentionText() {}

    /** 引用消息只改回复正文，引用快照和其他字段保留原值。 */
    static Result publicContent(String content, Integer msgType, List<ImMentionVO> mentions,
                                List<MentionRange> ranges, Map<Long, String> remarks,
                                ImMessageContentValidator contentValidator)
    {
        boolean ranged = ranges != null && !ranges.isEmpty();
        if (mentions.isEmpty() && !ranged) return new Result(content, mentions);
        if (Objects.equals(msgType, ImMessageContentValidator.TEXT_MESSAGE_TYPE))
        {
            return canonicalize(content, mentions, ranges, remarks);
        }
        if (Objects.equals(msgType, ImMessageContentValidator.QUOTED_MESSAGE_TYPE))
        {
            ObjectNode quote = (ObjectNode) contentValidator.parseQuoteContent(content);
            String text = quote.path("text").asText();
            Result normalized = canonicalize(text, mentions, ranges, remarks);
            String publicContent = text.equals(normalized.text()) ? content : quote.put("text", normalized.text()).toString();
            return new Result(publicContent, normalized.mentions());
        }
        if (ranged) throw new ServiceException("该消息类型不支持正文提及");
        return new Result(content, mentions);
    }

    static Result recoverLegacyContent(String content, Integer msgType, List<ImMentionVO> mentions, Long senderId,
                                       Map<Long, Map<Long, String>> remarksBySender, ImUserMapper userMapper,
                                       ImMessageContentValidator contentValidator)
    {
        if (mentions.isEmpty() || content == null || content.indexOf('@') < 0
                || mentions.stream().anyMatch(mention -> mention.getStart() != null)
                || (!Objects.equals(msgType, ImMessageContentValidator.TEXT_MESSAGE_TYPE)
                    && !Objects.equals(msgType, ImMessageContentValidator.QUOTED_MESSAGE_TYPE)))
        {
            return new Result(content, mentions);
        }
        Map<Long, String> remarks = hasPersonalMention(mentions)
                ? remarksBySender.computeIfAbsent(senderId, id -> senderRemarks(userMapper, id)) : Map.of();
        try
        {
            return publicContent(content, msgType, mentions, null, remarks, contentValidator);
        }
        catch (ServiceException ignored)
        {
            // 兼容以前写入的不完整引用结构。
            return new Result(content, mentions);
        }
    }

    static Map<Long, String> senderRemarks(ImUserMapper userMapper, Long senderId)
    {
        if (senderId == null || senderId <= 0) return Map.of();
        Map<Long, String> remarks = new HashMap<>();
        userMapper.selectFriendRemarks(senderId).forEach(entry -> {
            if (entry.getUserId() != null && entry.getRemark() != null) remarks.put(entry.getUserId(), entry.getRemark());
        });
        return remarks;
    }

    static boolean hasPersonalMention(List<ImMentionVO> mentions)
    {
        return mentions.stream().anyMatch(mention -> mention.getUserId() != null && mention.getUserId() > 0);
    }

    private static Result canonicalize(String text, List<ImMentionVO> mentions, List<MentionRange> requested,
                                       Map<Long, String> senderRemarks)
    {
        if (requested == null || requested.isEmpty())
        {
            return rewrite(text, mentions, matchLegacy(text, mentions, senderRemarks));
        }

        Map<Long, ImMentionVO> byId = new HashMap<>();
        mentions.forEach(mention -> byId.put(mention.getUserId(), mention));
        List<Occurrence> ranges = new ArrayList<>(requested.size());
        for (MentionRange range : requested)
        {
            if (range == null || range.userId() == null || range.start() == null || range.end() == null
                    || range.start() < 0 || range.end() - (long) range.start() < 2 || range.end() > text.length()
                    || text.charAt(range.start()) != '@'
                    || (range.end() < text.length() && Character.isLowSurrogate(text.charAt(range.end()))))
            {
                throw new ServiceException("提及位置无效，请重新选择成员");
            }
            ImMentionVO mention = byId.get(range.userId());
            if (mention == null)
            {
                throw new ServiceException("提及的成员已不可用，请重新选择");
            }
            ranges.add(new Occurrence(range.start(), range.end(), mention));
        }
        ranges.sort(Comparator.comparingInt(Occurrence::start));
        int previousEnd = 0;
        for (Occurrence range : ranges)
        {
            if (range.start() < previousEnd)
            {
                throw new ServiceException("提及位置有重叠，请重新选择成员");
            }
            previousEnd = range.end();
        }
        return rewrite(text, mentions, ranges);
    }

    private static List<Occurrence> matchLegacy(String text, List<ImMentionVO> mentions, Map<Long, String> senderRemarks)
    {
        Map<String, ImMentionVO> targets = new HashMap<>();
        Set<String> ambiguous = new HashSet<>();
        for (ImMentionVO mention : mentions)
        {
            addLegacyTarget(targets, ambiguous, mention.getNickName(), mention);
            addLegacyTarget(targets, ambiguous, senderRemarks.get(mention.getUserId()), mention);
        }
        ambiguous.forEach(targets::remove);
        List<String> tokens = targets.keySet().stream().sorted(Comparator.comparingInt(String::length).reversed()).toList();
        List<Occurrence> ranges = new ArrayList<>();
        for (int start = text.indexOf('@'); start >= 0; start = text.indexOf('@', start + 1))
        {
            if (start > 0 && isEmailCharacter(text.charAt(start - 1))) continue;
            for (String token : tokens)
            {
                int end = start + token.length();
                if (text.startsWith(token, start) && (end == text.length() || isTerminator(text.codePointAt(end))))
                {
                    ranges.add(new Occurrence(start, end, targets.get(token)));
                    start = end - 1;
                    break;
                }
            }
        }
        return ranges;
    }

    private static void addLegacyTarget(Map<String, ImMentionVO> targets, Set<String> ambiguous, String name, ImMentionVO mention)
    {
        if (name == null || name.isBlank()) return;
        String token = "@" + name;
        ImMentionVO other = targets.putIfAbsent(token, mention);
        if (other != null && !Objects.equals(other.getUserId(), mention.getUserId())) ambiguous.add(token);
    }

    private static boolean isEmailCharacter(char ch)
    {
        return (ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z') || (ch >= '0' && ch <= '9')
                || ".%+_-".indexOf(ch) >= 0;
    }

    private static boolean isTerminator(int ch)
    {
        return Character.isWhitespace(ch) || Character.isSpaceChar(ch) || Character.getType(ch) == Character.OTHER_SYMBOL
                || "\u200B\u200C\u200D\uFEFF,.:;!?)]}>/\\~-—…·，。：；！？、）】》」』”。’".indexOf(ch) >= 0;
    }

    private static Result rewrite(String text, List<ImMentionVO> mentions, List<Occurrence> ranges)
    {
        if (ranges.isEmpty()) return new Result(text, mentions);
        StringBuilder result = new StringBuilder(text.length());
        List<ImMentionVO> resolved = new ArrayList<>();
        Set<Long> located = new HashSet<>();
        int cursor = 0;
        for (Occurrence range : ranges)
        {
            ImMentionVO mention = range.mention();
            result.append(text, cursor, range.start());
            int start = result.length();
            result.append('@').append(mention.getNickName());
            resolved.add(new ImMentionVO(mention.getUserId(), mention.getNickName(), start, result.length()));
            located.add(mention.getUserId());
            cursor = range.end();
        }
        result.append(text, cursor, text.length());
        // 旧的 ID-only 请求仍可能用于未读提醒，没有可靠位置时保持原快照。
        mentions.stream().filter(mention -> !located.contains(mention.getUserId())).forEach(resolved::add);
        return new Result(result.toString(), List.copyOf(resolved));
    }
}
