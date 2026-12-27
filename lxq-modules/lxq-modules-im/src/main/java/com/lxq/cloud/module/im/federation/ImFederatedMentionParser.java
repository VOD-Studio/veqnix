package com.lxq.cloud.module.im.federation;

import com.lxq.cloud.module.im.group.vo.ImMentionVO;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 从跨站文本消息正文解析 @提及（Kizuna v0.1.0 文本事件不含结构化提及字段）。
 *
 * <p>按群内活跃成员的群昵称、站内昵称、用户名、展示名与联邦地址最长优先匹配；
 * 仅群主/管理员允许解析 @所有人/@全体成员/@all/@everyone。
 * 提及快照保留正文命中的称呼和区间，展示时可按接收者视角替换。</p>
 */
final class ImFederatedMentionParser
{
    private static final int MAX_MENTIONS = 200;
    private static final int MAX_HANDLE_LENGTH = 320; // 联邦地址可长于 160 字符的公开昵称
    private static final int MAX_SNAPSHOT_NAME = 60;
    private static final List<String> ALL_HANDLES = List.of("所有人", "全体成员", "everyone", "all");

    record MemberIdentity(long userId, List<String> handles, boolean bot)
    {
        MemberIdentity(long userId, List<String> handles)
        {
            this(userId, handles, false);
        }
    }

    private record Candidate(long userId, String handle) {}

    private ImFederatedMentionParser()
    {
    }

    static List<ImMentionVO> parse(String text, long senderId, boolean canMentionAll, List<MemberIdentity> activeMembers)
    {
        if (text == null || text.isBlank() || text.indexOf('@') < 0)
        {
            return List.of();
        }
        List<Candidate> candidates = buildCandidates(senderId, canMentionAll, activeMembers);
        if (candidates.isEmpty())
        {
            return List.of();
        }

        List<ImMentionVO> resolved = new ArrayList<>();
        int length = text.length();
        for (int index = 0; index < length && resolved.size() < MAX_MENTIONS; index++)
        {
            if (text.charAt(index) != '@')
            {
                continue;
            }
            if (index > 0 && isHandlePrefixChar(text.charAt(index - 1)))
            {
                continue;
            }
            int start = index + 1;
            if (start >= length)
            {
                break;
            }
            for (Candidate candidate : candidates)
            {
                int handleLength = candidate.handle().length();
                int end = start + handleLength;
                if (end > length)
                {
                    continue;
                }
                if (!text.regionMatches(true, start, candidate.handle(), 0, handleLength))
                {
                    continue;
                }
                if (end < length && !isTerminator(text.charAt(end)))
                {
                    continue;
                }
                // 地址后的英文句点、连字符或端口可能仍是域名的一部分，例如 home.test.example。
                if (end + 1 < length && candidate.handle().contains("@")
                        && ".-:".indexOf(text.charAt(end)) >= 0 && isHandlePrefixChar(text.charAt(end + 1)))
                {
                    continue;
                }
                String matched = shorten(text.substring(start, end), MAX_SNAPSHOT_NAME);
                resolved.add(new ImMentionVO(candidate.userId(), matched, index, end));
                index = end - 1;
                break;
            }
        }
        return List.copyOf(resolved);
    }

    /** 文本协议没有独立的收件人字段，昵称必须可唯一定位，且不能撞上全体提醒。 */
    static boolean uniqueNickname(ImMentionVO mention, List<MemberIdentity> members)
    {
        String name = mention.getNickName();
        if (name == null || name.isBlank() || name.equals("跨站成员") || name.contains("@")
                || ALL_HANDLES.stream().anyMatch(name::equalsIgnoreCase)) return false;
        boolean found = false;
        for (MemberIdentity member : members)
        {
            if (member.handles().stream().noneMatch(name::equalsIgnoreCase)) continue;
            if (member.userId() != mention.getUserId()) return false;
            found = true;
        }
        return found;
    }

    private static List<Candidate> buildCandidates(long senderId, boolean canMentionAll, List<MemberIdentity> activeMembers)
    {
        List<Candidate> candidates = new ArrayList<>();
        if (canMentionAll)
        {
            ALL_HANDLES.forEach(handle -> candidates.add(new Candidate(ImMentionVO.ALL_USER_ID, handle)));
        }
        var owners = new java.util.TreeMap<String,Long>(String.CASE_INSENSITIVE_ORDER);
        if (activeMembers != null)
        {
            for (MemberIdentity member : activeMembers)
            {
                if (member == null || member.userId() == senderId || member.handles() == null)
                {
                    continue;
                }
                for (String raw : member.handles())
                {
                    if (raw == null)
                    {
                        continue;
                    }
                    String handle = raw.strip();
                    if (!handle.isEmpty() && handle.length() <= MAX_HANDLE_LENGTH)
                    {
                        if (ALL_HANDLES.stream().anyMatch(handle::equalsIgnoreCase)) continue;
                        owners.merge(handle, member.userId(), (a,b) -> a.equals(b) ? a : 0L);
                    }
                }
            }
        }
        // 对端纯文本没有选人 ID，同名时不能默认为编号最小的成员。
        owners.forEach((handle, id) -> {
            if (id != 0L) candidates.add(new Candidate(id, handle));
        });
        candidates.sort(Comparator.comparingInt((Candidate item) -> item.handle().length()).reversed()
                .thenComparingLong(Candidate::userId));
        return candidates;
    }

    /** 邮箱/地址中间的 @（如 foo@bar.com）前导字符为 ASCII 标识字符，不作为提及起点。 */
    private static boolean isHandlePrefixChar(char ch)
    {
        return (ch >= 'a' && ch <= 'z')
                || (ch >= 'A' && ch <= 'Z')
                || (ch >= '0' && ch <= '9')
                || ch == '.' || ch == '_' || ch == '+' || ch == '-';
    }

    /** 提及结尾边界：空白、零宽字符、常见中英文标点、以及非代理/表情符号边界（排除字母数字、下划线和 @）。 */
    private static boolean isTerminator(char ch)
    {
        if (Character.isWhitespace(ch) || Character.isSpaceChar(ch)
                || ch == '\u200B' || ch == '\u200C' || ch == '\u200D' || ch == '\uFEFF')
        {
            return true;
        }
        if (Character.isHighSurrogate(ch))
        {
            return true;
        }
        int type = Character.getType(ch);
        if (type == Character.OTHER_SYMBOL)
        {
            return true;
        }
        return switch (ch)
        {
            case ',', '.', ':', ';', '!', '?', ')', ']', '}', '>', '/', '\\', '~', '-', '—', '…', '·',
                 '，', '。', '：', '；', '！', '？', '、', '）', '】', '》', '「', '」', '『', '』', '“', '”', '‘', '’' -> true;
            default -> false;
        };
    }

    private static String shorten(String value, int limit)
    {
        return value.codePointCount(0, value.length()) <= limit
                ? value
                : value.substring(0, value.offsetByCodePoints(0, limit));
    }
}
