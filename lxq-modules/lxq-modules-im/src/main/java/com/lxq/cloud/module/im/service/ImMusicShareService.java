package com.lxq.cloud.module.im.service;

import com.lxq.cloud.module.im.mapper.ImMusicShareMapper;
import com.lxq.cloud.module.im.vo.ImMusicShareVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** 本人的单聊和群聊里最近分享过的歌。 */
@Service
@RequiredArgsConstructor
public class ImMusicShareService
{
    private static final int RECENT_DAYS = 90;
    private static final int MAX_LIMIT = 50;

    /** 同一首歌会被反复分享，多取一些再去重 */
    private static final int SCAN_LIMIT = 200;

    /** 与前端 musicShare.js 的站内分享文案一致，用户附带其他文字的消息不算 */
    private static final Pattern SHARE = Pattern.compile("分享歌曲：([^\\r\\n]+)\\r?\\n歌手：([^\\r\\n]*)\\r?\\n"
            + "(?:时长：(\\d{1,4}:[0-5]\\d)\\r?\\n)?https://music\\.163\\.com/song\\?id=([1-9]\\d{0,18})");

    private final ImMusicShareMapper mapper;

    public List<ImMusicShareVO> recent(Long userId, int limit)
    {
        LocalDateTime since = LocalDateTime.now().minusDays(RECENT_DAYS);
        Map<String, ImMusicShareVO> songs = new LinkedHashMap<>();
        Stream.concat(mapper.selectDirect(userId, since, SCAN_LIMIT).stream(),
                        mapper.selectGroups(userId, since, SCAN_LIMIT).stream())
                .sorted(Comparator.comparing(ImMusicShareVO::getSendTime).reversed())
                .filter(ImMusicShareService::parse)
                .forEach(share -> songs.putIfAbsent(share.getTrackId(), share));
        return songs.values().stream().limit(Math.max(1, Math.min(limit, MAX_LIMIT))).toList();
    }

    private static boolean parse(ImMusicShareVO share)
    {
        Matcher matcher = SHARE.matcher(share.getContent());
        if (!matcher.matches())
        {
            return false;
        }
        share.setTitle(matcher.group(1));
        share.setArtist(matcher.group(2));
        share.setDuration(matcher.group(3) == null ? "" : matcher.group(3));
        share.setTrackId(matcher.group(4));
        return true;
    }
}
