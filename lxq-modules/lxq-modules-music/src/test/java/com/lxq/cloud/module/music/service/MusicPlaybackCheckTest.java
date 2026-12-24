package com.lxq.cloud.module.music.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.music.config.MusicProperties;
import com.lxq.cloud.module.music.entity.MusicAccount;
import com.lxq.cloud.module.music.provider.MusicCredential;
import com.lxq.cloud.module.music.provider.MusicProvider;
import com.lxq.cloud.module.music.provider.MusicProviderException;
import com.lxq.cloud.module.music.provider.MusicProviderException.Reason;
import com.lxq.cloud.module.music.provider.MusicProviderRegistry;
import com.lxq.cloud.module.music.provider.ProviderModels.PlaybackDenial;
import com.lxq.cloud.module.music.provider.ProviderModels.Profile;
import com.lxq.cloud.module.music.provider.ProviderModels.SongUrl;
import com.lxq.cloud.module.music.service.MusicAccountService.Binding;
import com.lxq.cloud.module.music.vo.MusicTrackVO;
import com.lxq.common.redis.service.RedisService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MusicPlaybackCheckTest
{
    private static final String SONG = "190326";
    private static final String FULL_STREAM = "https://music.test/full.mp3";
    private static final long VIP_VIEWER = 41L;
    private static final long OTHER_VIEWER = 42L;

    private final MusicProvider provider = mock(MusicProvider.class);
    private final MusicAccountService accounts = mock(MusicAccountService.class);
    private final RedisService redis = mock(RedisService.class);
    private final MusicCredential viewerCredential = new MusicCredential("vip-viewer-fixture-cookie");
    private final MusicAccount account = new MusicAccount();

    private MusicCatalogService catalog;
    private MusicStreamService stream;

    @BeforeEach
    void setUp()
    {
        when(provider.code()).thenReturn("netease");
        when(provider.displayName()).thenReturn("网易云音乐");
        MusicProperties properties = new MusicProperties();
        MusicProperties.Provider netease = new MusicProperties.Provider();
        netease.setEnabled(true);
        properties.setProviders(Map.of("netease", netease));
        properties.setQuality("lossless");
        MusicProviderRegistry registry = new MusicProviderRegistry(List.of(provider), properties);
        MusicStreamSigner signer = new MusicStreamSigner("unit-test-signing-key", 6);
        stream = new MusicStreamService(signer, accounts, registry, redis, properties);
        catalog = new MusicCatalogService(registry, accounts, mock(MusicSitePlaylistService.class), signer, stream,
                redis, new ObjectMapper(), properties);

        account.setId(7L);
        account.setUserId(VIP_VIEWER);
        account.setProviderUserId("901");
        when(accounts.binding(VIP_VIEWER, "netease")).thenReturn(new Binding(account, viewerCredential));
        when(accounts.binding(OTHER_VIEWER, "netease")).thenReturn(Binding.ANONYMOUS);
        when(provider.profile(viewerCredential)).thenReturn(new Profile("901", "绑定账号", ""));

        MusicTrackVO song = new MusicTrackVO();
        song.setId(SONG);
        song.setTitle("黄昏");
        song.setAccess("vip");
        song.setPlayable(false);
        when(provider.song(anyString(), any(MusicCredential.class))).thenReturn(song);

        Map<String, String> cachedStreams = new HashMap<>();
        when(redis.<String>getCacheObject(anyString())).thenAnswer(call -> cachedStreams.get(call.getArgument(0)));
        doAnswer(call -> {
            cachedStreams.put(call.getArgument(0), call.getArgument(1));
            return null;
        }).when(redis).setCacheObject(anyString(), anyString(), anyLong(), any(TimeUnit.class));
    }

    @Test
    void verifiedVipPlaybackUsesOnlyTheViewerBindingAndWarmCacheAtSameQuality()
    {
        when(provider.songUrl(SONG, "lossless", viewerCredential)).thenReturn(SongUrl.unplayable());
        when(provider.songUrl(SONG, "standard", viewerCredential)).thenReturn(new SongUrl(FULL_STREAM, false, 0, 0));
        when(provider.songUrl(SONG, "lossless", MusicCredential.ANONYMOUS))
                .thenReturn(SongUrl.unplayable(PlaybackDenial.VIP_REQUIRED));

        MusicTrackVO entitled = catalog.checkedUserTrack(VIP_VIEWER, SONG, "lossless");
        assertTrue(entitled.isPlayable(), "实际单曲返回的整首直链覆盖曲库的预计不可播状态");
        assertFalse(entitled.getTrial());
        assertNull(entitled.getPlaybackIssue());
        assertEquals(FULL_STREAM, openSigned(entitled, VIP_VIEWER, "lossless").url());

        MusicTrackVO other = catalog.checkedUserTrack(OTHER_VIEWER, SONG, "lossless");
        assertFalse(other.isPlayable());
        assertNull(other.getStream());
        assertEquals("ACCOUNT_REQUIRED", other.getPlaybackIssue().code());
        assertTrue(other.getPlaybackIssue().message().contains("VIP"));
        verify(provider).song(SONG, viewerCredential);
        verify(provider).songUrl(SONG, "lossless", viewerCredential);
        verify(provider).songUrl(SONG, "standard", viewerCredential);
    }

    @Test
    void expiredBindingDoesNotFallBackToAnonymousAudio()
    {
        when(provider.songUrl(SONG, "standard", viewerCredential)).thenReturn(SongUrl.unplayable(PlaybackDenial.VIP_REQUIRED));
        when(provider.profile(viewerCredential)).thenThrow(new MusicProviderException(Reason.UNAUTHORIZED, "code=301"));

        MusicTrackVO expired = catalog.checkedUserTrack(VIP_VIEWER, SONG, "standard");
        assertFalse(expired.isPlayable());
        assertNull(expired.getStream());
        assertEquals("ACCOUNT_EXPIRED", expired.getPlaybackIssue().code());
        verify(accounts).markExpired(account);
        verify(provider, never()).songUrl(anyString(), anyString(), eq(MusicCredential.ANONYMOUS));
    }

    @Test
    void expiredBindingStillPlaysAnonymouslyAuthorizedCompleteFreeTrack()
    {
        when(accounts.binding(VIP_VIEWER, "netease")).thenReturn(new Binding(account, MusicCredential.ANONYMOUS));
        MusicTrackVO free = new MusicTrackVO();
        free.setId(SONG);
        free.setAccess("free");
        when(provider.song(SONG, MusicCredential.ANONYMOUS)).thenReturn(free);
        when(provider.songUrl(SONG, "standard", MusicCredential.ANONYMOUS)).thenReturn(new SongUrl(FULL_STREAM, false, 0, 0));

        MusicTrackVO playable = catalog.checkedUserTrack(VIP_VIEWER, SONG, "standard");
        assertTrue(playable.isPlayable());
        assertEquals(FULL_STREAM, openSigned(playable, VIP_VIEWER, "standard").url());
        verify(provider, never()).songUrl(SONG, "standard", viewerCredential);
    }

    @Test
    void recheckingTrialCanPickUpMembershipChangeOnSameAccount()
    {
        when(provider.songUrl(SONG, "standard", viewerCredential)).thenReturn(
                new SongUrl("https://music.test/trial.mp3", true, 0, 30_000), new SongUrl(FULL_STREAM, false, 0, 0));

        MusicTrackVO trial = catalog.checkedUserTrack(VIP_VIEWER, SONG, "standard");
        assertTrue(trial.isPlayable());
        assertTrue(trial.getTrial());
        assertTrue(openSigned(trial, VIP_VIEWER, "standard").trial());

        MusicTrackVO full = catalog.checkedUserTrack(VIP_VIEWER, SONG, "standard");
        assertTrue(full.isPlayable());
        assertFalse(full.getTrial());
        assertEquals(FULL_STREAM, openSigned(full, VIP_VIEWER, "standard").url());
        verify(provider, times(2)).songUrl(SONG, "standard", viewerCredential);
    }

    @Test
    void validBindingKeepsSpecificRegionDenial()
    {
        when(provider.songUrl(SONG, "lossless", viewerCredential)).thenReturn(SongUrl.unplayable(PlaybackDenial.REGION_RESTRICTED));

        MusicTrackVO denied = catalog.checkedUserTrack(VIP_VIEWER, SONG, "lossless");
        assertFalse(denied.isPlayable());
        assertEquals("REGION_RESTRICTED", denied.getPlaybackIssue().code());
        assertTrue(denied.getPlaybackIssue().message().contains("地区"));
        verify(provider, never()).songUrl(SONG, "standard", viewerCredential);
        verify(accounts, never()).markExpired(account);
    }

    private MusicStreamService.StreamResult openSigned(MusicTrackVO track, long userId, String quality)
    {
        URI url = URI.create(track.getStream());
        Map<String, String> params = Arrays.stream(url.getRawQuery().split("&"))
                .map(pair -> pair.split("=", 2)).collect(Collectors.toMap(pair -> pair[0], pair -> pair[1]));
        assertEquals(String.valueOf(userId), params.get("u"));
        return stream.resolve(SONG, userId, Long.parseLong(params.get("exp")), params.get("sig"), quality);
    }
}
