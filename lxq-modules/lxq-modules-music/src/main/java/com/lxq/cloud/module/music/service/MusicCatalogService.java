package com.lxq.cloud.module.music.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.music.config.MusicProperties;
import com.lxq.cloud.module.music.provider.MusicCapability;
import com.lxq.cloud.module.music.provider.MusicCredential;
import com.lxq.cloud.module.music.provider.MusicId;
import com.lxq.cloud.module.music.provider.MusicProvider;
import com.lxq.cloud.module.music.provider.MusicProviderException;
import com.lxq.cloud.module.music.provider.MusicProviderException.Reason;
import com.lxq.cloud.module.music.provider.MusicProviderRegistry;
import com.lxq.cloud.module.music.provider.MusicQuality;
import com.lxq.cloud.module.music.provider.ProviderModels.Page;
import com.lxq.cloud.module.music.provider.ProviderModels.PlaylistFilter;
import com.lxq.cloud.module.music.vo.MusicLyricsVO;
import com.lxq.cloud.module.music.vo.MusicPlaylistVO;
import com.lxq.cloud.module.music.vo.MusicPortalConfigVO;
import com.lxq.cloud.module.music.vo.MusicProviderVO;
import com.lxq.cloud.module.music.vo.MusicSearchVO;
import com.lxq.cloud.module.music.vo.MusicTrackVO;
import com.lxq.common.core.exception.ServiceException;
import com.lxq.common.redis.service.RedisService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * 曲库读取：按 ID 前缀或 provider 参数路由到具体音乐来源，输出 kite-player 数据结构。
 *
 * <p>两种身份：public（匿名访客，仅限已启用的站点歌单及其曲目，uid=0 签名）与 user（登录用户，任意内容，
 * 有正常绑定时带平台凭据读取并按其权益播放）。匿名结果在 Redis 短缓存（按平台隔离）；带凭据的结果不缓存。
 * 平台判定凭据失效时落库标记，读接口按匿名重试一次，不因账号问题整体失败。</p>
 *
 * @author lxq
 */
@Service
public class MusicCatalogService
{
    private static final Logger log = LoggerFactory.getLogger(MusicCatalogService.class);

    private static final String CACHE_PREFIX = "music:cache:";

    private static final int PLAYLIST_TRACK_LIMIT = 1000;

    private final MusicProviderRegistry registry;

    private final MusicAccountService accountService;

    private final MusicSitePlaylistService sitePlaylistService;

    private final MusicStreamSigner signer;

    private final MusicStreamService streamService;

    private final RedisService redisService;

    private final ObjectMapper objectMapper;

    private final MusicProperties properties;

    public MusicCatalogService(MusicProviderRegistry registry, MusicAccountService accountService,
            MusicSitePlaylistService sitePlaylistService, MusicStreamSigner signer, MusicStreamService streamService, RedisService redisService,
            ObjectMapper objectMapper, MusicProperties properties)
    {
        this.registry = registry;
        this.accountService = accountService;
        this.sitePlaylistService = sitePlaylistService;
        this.signer = signer;
        this.streamService = streamService;
        this.redisService = redisService;
        this.objectMapper = objectMapper;
        this.properties = properties;
    }

    public MusicPortalConfigVO portalConfig()
    {
        MusicPortalConfigVO vo = new MusicPortalConfigVO();
        vo.setQuality(quality());
        if (!registry.anyEnabled())
        {
            return vo;
        }
        vo.setPlaylists(sitePlaylistService.enabledPlaylists().stream().map(MusicId::toString).toList());
        vo.setEnabled(true);
        return vo;
    }

    /** 已启用来源（health 只在后台状态里查，门户不触发上游探活） */
    public List<MusicProviderVO> providers(boolean withHealth)
    {
        return registry.all().stream().map(p -> {
            MusicProviderVO vo = new MusicProviderVO();
            vo.setCode(p.code());
            vo.setName(p.displayName());
            vo.setDefaultProvider(p.code().equals(registry.defaultCode()));
            vo.setCapabilities(p.capabilities().stream().map(Enum::name).sorted().toList());
            vo.setHealth(withHealth ? p.health() : null);
            return vo;
        }).toList();
    }

    // ============ 播放器数据源 ============

    public MusicPlaylistVO publicPlaylist(String playlistId)
    {
        MusicId id = MusicId.parse(playlistId);
        if (!registry.isEnabled(id.provider()) || !sitePlaylistService.isEnabledPlaylist(id))
        {
            throw notAllowed();
        }
        return signTracks(anonymousPlaylist(id), 0L, true);
    }

    public MusicTrackVO publicTrack(String songId)
    {
        return signTrack(requirePublicTrack(songId), 0L, true);
    }

    public MusicLyricsVO publicLyrics(String songId)
    {
        requirePublicTrack(songId);
        return lyrics(songId);
    }

    public MusicPlaylistVO userPlaylist(Long userId, String playlistId)
    {
        MusicId id = MusicId.parse(playlistId);
        MusicProvider provider = registry.of(id);
        return withUser(userId, provider, credential -> signTracks(
                provider.playlist(id.rawId(), PLAYLIST_TRACK_LIMIT, credential), userId, false));
    }

    public MusicTrackVO userTrack(Long userId, String songId)
    {
        MusicId id = MusicId.parse(songId);
        MusicProvider provider = registry.of(id);
        return withUser(userId, provider, credential -> signTrack(provider.song(id.rawId(), credential), userId, false));
    }

    /** 点击歌曲时以当前站点用户的绑定确认真实播放权益，批量曲库数据保持轻量。 */
    public MusicTrackVO checkedUserTrack(Long userId, String songId, String quality)
    {
        MusicId id = MusicId.parse(songId);
        MusicProvider provider = registry.of(id);
        MusicAccountService.Binding binding = accountService.binding(userId, provider.code());
        MusicTrackVO track = new MusicTrackVO();
        track.setId(id.toString());
        try
        {
            track = provider.song(id.rawId(), binding.credential());
        }
        catch (MusicProviderException e)
        {
            if (!binding.anonymous() && e.is(Reason.UNAUTHORIZED))
            {
                accountService.markExpired(binding.account());
                binding = new MusicAccountService.Binding(binding.account(), MusicCredential.ANONYMOUS);
                try
                {
                    track = provider.song(id.rawId(), binding.credential());
                }
                catch (MusicProviderException retry)
                {
                    return unavailableTrack(track, MusicStreamService.expiredAccount(provider));
                }
            }
            else
            {
                throw translate(e);
            }
        }
        MusicStreamService.StreamResult playback = streamService.checkPlayback(provider, id.rawId(), quality, binding, track.getAccess());
        if (playback.url() == null)
        {
            return unavailableTrack(track, playback);
        }
        MusicTrackVO signed = signTrack(track, userId, false);
        signed.setPlayable(true);
        signed.setTrial(playback.trial());
        signed.setPlaybackIssue(null);
        return signed;
    }

    private static MusicTrackVO unavailableTrack(MusicTrackVO source, MusicStreamService.StreamResult playback)
    {
        MusicTrackVO track = source.copy();
        track.setPlayable(false);
        track.setTrial(false);
        track.setStream(null);
        track.setPlaybackIssue(new MusicTrackVO.PlaybackIssue(playback.reason(), playback.message()));
        return track;
    }

    /** 歌词与账号无关，按歌曲缓存 12 小时；增强信息因故障缺失时只缓存 5 分钟 */
    public MusicLyricsVO lyrics(String songId)
    {
        MusicId id = MusicId.parse(songId);
        MusicProvider provider = registry.of(id);
        String key = cacheKey(provider, "lyric:" + id.rawId());
        MusicLyricsVO hit = readCache(key, new TypeReference<MusicLyricsVO>() {});
        if (hit != null)
        {
            return hit;
        }
        MusicLyricsVO lyrics = call(() -> provider.lyrics(id.rawId()));
        writeCache(key, lyrics, lyrics.isPartial() ? 300 : 12 * 3600);
        return lyrics;
    }

    // ============ 音乐页 ============

    public MusicSearchVO search(Long userId, String keyword, String type, int limit, int offset, String providerCode)
    {
        String kw = requireKeyword(keyword);
        MusicProvider provider = registry.require(providerCode, MusicCapability.SEARCH);
        String normalizedType = "playlist".equalsIgnoreCase(type) ? "playlist" : "song";
        int safeLimit = Math.min(Math.max(1, limit), 50);
        int safeOffset = Math.max(0, Math.min(offset, 1000));
        return withUser(userId, provider, credential -> {
            MusicSearchVO vo = new MusicSearchVO();
            vo.setType(normalizedType);
            if ("playlist".equals(normalizedType))
            {
                Page<MusicPlaylistVO> page = cachedIfAnonymous(provider, credential,
                        "search:playlist:" + kw + ":" + safeLimit + ":" + safeOffset, 600, new TypeReference<Page<MusicPlaylistVO>>() {},
                        () -> provider.searchPlaylists(kw, safeLimit, safeOffset, credential));
                vo.setPlaylists(page.items());
                vo.setTotal(page.total());
            }
            else
            {
                Page<MusicTrackVO> page = cachedIfAnonymous(provider, credential,
                        "search:song:" + kw + ":" + safeLimit + ":" + safeOffset, 600, new TypeReference<Page<MusicTrackVO>>() {},
                        () -> provider.searchSongs(kw, safeLimit, safeOffset, credential));
                vo.setSongs(signAll(page.items(), userId));
                vo.setTotal(page.total());
            }
            return vo;
        });
    }

    public List<String> suggest(String keyword, String providerCode)
    {
        String kw = keyword == null ? "" : keyword.strip();
        if (kw.isEmpty() || kw.length() > 100)
        {
            return List.of();
        }
        MusicProvider provider = registry.require(providerCode, MusicCapability.SUGGEST);
        return cached(provider, "suggest:" + kw.toLowerCase(Locale.ROOT), 600, new TypeReference<List<String>>() {},
                () -> provider.suggest(kw));
    }

    public List<Map<String, Object>> hotKeywords(String providerCode)
    {
        MusicProvider provider = registry.require(providerCode, MusicCapability.HOT_SEARCH);
        return cached(provider, "hot", 600, new TypeReference<List<Map<String, Object>>>() {}, () ->
                provider.hotKeywords().stream().limit(20).map(h -> {
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("keyword", h.keyword());
                    item.put("score", h.score());
                    return item;
                }).toList());
    }

    public List<MusicPlaylistVO> recommendPlaylists(int limit, String providerCode)
    {
        int safeLimit = Math.min(Math.max(1, limit), 30);
        MusicProvider provider = registry.require(providerCode, MusicCapability.RECOMMEND_PLAYLISTS);
        return cached(provider, "recommend:playlists:" + safeLimit, 1800, new TypeReference<List<MusicPlaylistVO>>() {},
                () -> provider.recommendPlaylists(safeLimit));
    }

    public List<MusicTrackVO> newSongs(Long userId, int limit, String providerCode)
    {
        int safeLimit = Math.min(Math.max(1, limit), 30);
        MusicProvider provider = registry.require(providerCode, MusicCapability.NEW_SONGS);
        return withUser(userId, provider, credential -> signAll(cachedIfAnonymous(provider, credential,
                "newsongs:" + safeLimit, 3600, new TypeReference<List<MusicTrackVO>>() {},
                () -> provider.newSongs(safeLimit, credential)), userId));
    }

    public List<MusicPlaylistVO> toplists(String providerCode)
    {
        MusicProvider provider = registry.require(providerCode, MusicCapability.TOPLIST);
        return cached(provider, "toplists", 3600, new TypeReference<List<MusicPlaylistVO>>() {}, provider::toplists);
    }

    public MusicPlaylistVO album(Long userId, String albumId)
    {
        MusicId id = MusicId.parse(albumId);
        MusicProvider provider = registry.of(id);
        requireCapability(provider, MusicCapability.ALBUM);
        return withUser(userId, provider, credential -> signTracks(cachedIfAnonymous(provider, credential,
                "album:" + id.rawId(), 24 * 3600, new TypeReference<MusicPlaylistVO>() {},
                () -> provider.album(id.rawId(), credential)), userId, false));
    }

    public List<MusicTrackVO> artistTopSongs(Long userId, String artistId)
    {
        MusicId id = MusicId.parse(artistId);
        MusicProvider provider = registry.of(id);
        requireCapability(provider, MusicCapability.ARTIST);
        return withUser(userId, provider, credential -> signAll(cachedIfAnonymous(provider, credential,
                "artist:" + id.rawId(), 3600, new TypeReference<List<MusicTrackVO>>() {},
                () -> provider.artistTopSongs(id.rawId(), credential)), userId));
    }

    public List<MusicTrackVO> dailyRecommend(Long userId, String providerCode)
    {
        MusicProvider provider = registry.require(providerCode, MusicCapability.DAILY_SONGS);
        return withBinding(userId, provider, binding -> signAll(provider.dailySongs(binding.credential()), userId));
    }

    public List<MusicPlaylistVO> dailyPlaylists(Long userId, String providerCode)
    {
        MusicProvider provider = registry.require(providerCode, MusicCapability.DAILY_PLAYLISTS);
        return withBinding(userId, provider, binding -> provider.dailyPlaylists(binding.credential()));
    }

    public List<MusicTrackVO> personalFm(Long userId, String providerCode)
    {
        MusicProvider provider = registry.require(providerCode, MusicCapability.PERSONAL_FM);
        return withBinding(userId, provider, binding -> signAll(provider.personalFm(binding.credential()), userId));
    }

    /** filter：all / created / subscribed */
    public Map<String, Object> myPlaylists(Long userId, String filter, int limit, int offset, String providerCode)
    {
        MusicProvider provider = registry.require(providerCode, MusicCapability.USER_PLAYLISTS);
        PlaylistFilter playlistFilter = switch (filter == null ? "" : filter.toLowerCase(Locale.ROOT))
        {
            case "created" -> PlaylistFilter.CREATED;
            case "subscribed" -> PlaylistFilter.SUBSCRIBED;
            default -> PlaylistFilter.ALL;
        };
        Page<MusicPlaylistVO> page = withBinding(userId, provider, binding -> provider.userPlaylists(
                binding.account().getProviderUserId(), playlistFilter, Math.min(Math.max(1, limit), 100),
                Math.max(0, offset), binding.credential()));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("total", page.total());
        result.put("records", page.items());
        return result;
    }

    public List<String> likedSongIds(Long userId, String providerCode)
    {
        MusicProvider provider = registry.require(providerCode, MusicCapability.LIKE);
        return withBinding(userId, provider, binding -> provider.likedSongIds(binding.account().getProviderUserId(),
                binding.credential()));
    }

    public boolean like(Long userId, String songId, boolean like)
    {
        MusicId id = MusicId.parse(songId);
        MusicProvider provider = registry.of(id);
        requireCapability(provider, MusicCapability.LIKE);
        return withBinding(userId, provider, binding -> provider.like(id.rawId(), like, binding.credential()));
    }

    // ============ 内部 ============

    private MusicTrackVO requirePublicTrack(String songId)
    {
        String id = MusicId.parse(songId).toString();
        ServiceException firstFailure = null;
        for (MusicId playlistId : sitePlaylistService.enabledPlaylists())
        {
            List<MusicTrackVO> tracks;
            try
            {
                tracks = anonymousPlaylist(playlistId).getTracks();
            }
            catch (ServiceException e)
            {
                // 某张站点歌单上游暂时取不到（下架/限流）不应连带其余歌单里的歌也播不了
                log.debug("[Music] 站点歌单 {} 读取失败，跳过: {}", playlistId, e.getMessage());
                firstFailure = firstFailure == null ? e : firstFailure;
                continue;
            }
            for (MusicTrackVO track : tracks == null ? List.<MusicTrackVO>of() : tracks)
            {
                if (id.equals(track.getId()))
                {
                    return track;
                }
            }
        }
        // 全部能读到的歌单里都没有：若有歌单读取失败，报上游错误（可能就在那张里），而不是误报"不在公开歌单"
        throw firstFailure != null ? firstFailure : notAllowed();
    }

    /** 匿名歌单（不含签名）缓存 10 分钟 */
    private MusicPlaylistVO anonymousPlaylist(MusicId id)
    {
        MusicProvider provider = registry.of(id);
        return cached(provider, "playlist:" + id.rawId(), 600, new TypeReference<MusicPlaylistVO>() {},
                () -> provider.playlist(id.rawId(), PLAYLIST_TRACK_LIMIT, MusicCredential.ANONYMOUS));
    }

    private MusicPlaylistVO signTracks(MusicPlaylistVO playlist, Long userId, boolean publicMode)
    {
        List<MusicTrackVO> tracks = playlist.getTracks() == null ? List.of() : playlist.getTracks();
        return playlist.withTracks(signAll(tracks, userId, publicMode));
    }

    private List<MusicTrackVO> signAll(List<MusicTrackVO> tracks, Long userId)
    {
        return signAll(tracks, userId, false);
    }

    private List<MusicTrackVO> signAll(List<MusicTrackVO> tracks, Long userId, boolean publicMode)
    {
        if (tracks.isEmpty())
        {
            return List.of();
        }
        long uid = publicMode || userId == null ? 0 : userId;
        Function<String, String> paths = signer.streamPathSigner(uid);
        return tracks.stream().map(track -> attachPlaybackLinks(track, paths.apply(track.getId()), publicMode)).toList();
    }

    private MusicTrackVO signTrack(MusicTrackVO source, Long userId, boolean publicMode)
    {
        long uid = publicMode || userId == null ? 0 : userId;
        return attachPlaybackLinks(source, signer.streamPath(source.getId(), uid), publicMode);
    }

    private static MusicTrackVO attachPlaybackLinks(MusicTrackVO source, String streamPath, boolean publicMode)
    {
        MusicTrackVO track = source.copy();
        track.setStream(streamPath);
        track.setLyrics((publicMode ? "/api/music/public/tracks/" : "/api/music/player/tracks/") + track.getId() + "/lyrics");
        return track;
    }

    /** 以用户在该平台的绑定执行（无绑定则匿名）；凭据被判失效时标记并按匿名重试一次 */
    private <T> T withUser(Long userId, MusicProvider provider, Function<MusicCredential, T> action)
    {
        MusicAccountService.Binding binding = accountService.binding(userId, provider.code());
        try
        {
            return action.apply(binding.credential());
        }
        catch (MusicProviderException e)
        {
            if (!binding.anonymous() && e.is(Reason.UNAUTHORIZED))
            {
                accountService.markExpired(binding.account());
                return call(() -> action.apply(MusicCredential.ANONYMOUS));
            }
            throw translate(e);
        }
    }

    /**
     * 必须登录的功能：凭据失效标记后直接提示重新扫码。
     *
     * <p>先校验会话（10 分钟内校验过则跳过）：网易云对失效 cookie 的每日推荐/私人 FM 不报错，而是静默返回
     * 非个性化内容（2026-10-30 实测），只看这些接口的返回永远发现不了过期，还会把大众推荐当成"我的推荐"展示。</p>
     */
    private <T> T withBinding(Long userId, MusicProvider provider, Function<MusicAccountService.Binding, T> action)
    {
        MusicAccountService.Binding binding = accountService.requireBinding(userId, provider.code());
        try
        {
            String verifiedKey = CACHE_PREFIX + provider.code() + ":session-ok:" + binding.account().getId() + ":"
                    + MusicStreamService.fingerprint(binding.credential());
            if (redisService.getCacheObject(verifiedKey) == null)
            {
                provider.profile(binding.credential());
                redisService.setCacheObject(verifiedKey, "1", 600L, TimeUnit.SECONDS);
            }
            return action.apply(binding);
        }
        catch (MusicProviderException e)
        {
            if (e.is(Reason.UNAUTHORIZED))
            {
                accountService.markExpired(binding.account());
                throw new ServiceException(provider.displayName() + "登录已失效，请重新扫码绑定");
            }
            throw translate(e);
        }
    }

    private static <T> T call(Supplier<T> supplier)
    {
        try
        {
            return supplier.get();
        }
        catch (MusicProviderException e)
        {
            throw translate(e);
        }
    }

    private static ServiceException translate(MusicProviderException e)
    {
        if (e.is(Reason.NOT_FOUND))
        {
            return new ServiceException("未找到对应的音乐资源", 404);
        }
        if (e.is(Reason.UNSUPPORTED) || e.is(Reason.DISABLED))
        {
            return new ServiceException(e.getMessage());
        }
        return new ServiceException(e.userMessage());
    }

    private static void requireCapability(MusicProvider provider, MusicCapability capability)
    {
        if (!provider.supports(capability))
        {
            throw new ServiceException(provider.displayName() + " 暂不支持此功能");
        }
    }

    private static String requireKeyword(String keyword)
    {
        String kw = keyword == null ? "" : keyword.strip();
        if (kw.isEmpty())
        {
            throw new ServiceException("请输入搜索关键词");
        }
        if (kw.length() > 100)
        {
            throw new ServiceException("搜索关键词过长");
        }
        return kw;
    }

    // ============ 缓存（只缓存匿名结果，按平台隔离） ============

    private <T> T cached(MusicProvider provider, String key, int ttlSeconds, TypeReference<T> type, Supplier<T> loader)
    {
        String cacheKey = cacheKey(provider, key);
        T hit = readCache(cacheKey, type);
        if (hit != null)
        {
            return hit;
        }
        T value = call(loader);
        writeCache(cacheKey, value, ttlSeconds);
        return value;
    }

    private <T> T cachedIfAnonymous(MusicProvider provider, MusicCredential credential, String key, int ttlSeconds,
            TypeReference<T> type, Supplier<T> loader)
    {
        // 带凭据时直接调用（异常交给 withUser 判断是否失效降级），不读写共享缓存
        return credential.anonymous() ? cached(provider, key, ttlSeconds, type, loader) : loader.get();
    }

    private static String cacheKey(MusicProvider provider, String key)
    {
        return CACHE_PREFIX + provider.code() + ":" + key;
    }

    private <T> T readCache(String cacheKey, TypeReference<T> type)
    {
        try
        {
            String json = redisService.getCacheObject(cacheKey);
            return json == null ? null : objectMapper.readValue(json, type);
        }
        catch (Exception e)
        {
            log.debug("[Music] 缓存读取失败 {}: {}", cacheKey, e.getMessage());
            return null;
        }
    }

    private void writeCache(String cacheKey, Object value, int ttlSeconds)
    {
        try
        {
            redisService.setCacheObject(cacheKey, objectMapper.writeValueAsString(value), (long) ttlSeconds, TimeUnit.SECONDS);
        }
        catch (Exception e)
        {
            log.debug("[Music] 缓存写入失败 {}: {}", cacheKey, e.getMessage());
        }
    }

    private String quality()
    {
        return MusicQuality.normalize(properties.getQuality());
    }

    private static ServiceException notAllowed()
    {
        return new ServiceException("该内容不在站点公开歌单中，登录后可播放", 404);
    }
}
