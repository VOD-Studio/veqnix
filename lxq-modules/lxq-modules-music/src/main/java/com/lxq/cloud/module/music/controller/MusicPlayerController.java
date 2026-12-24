package com.lxq.cloud.module.music.controller;

import com.lxq.cloud.module.music.service.MusicCatalogService;
import com.lxq.cloud.module.music.vo.MusicLyricsVO;
import com.lxq.cloud.module.music.vo.MusicPlaylistVO;
import com.lxq.cloud.module.music.vo.MusicTrackVO;
import com.lxq.common.core.domain.R;
import com.lxq.common.security.annotation.RequiresLogin;
import com.lxq.common.security.utils.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 登录用户的播放器数据源：任意歌单/单曲，绑定网易云账号时按其权益（含私有歌单、VIP）。
 *
 * @author lxq
 */
@RestController
@RequestMapping("/api/music/player")
@RequiresLogin
@Tag(name = "云音乐播放器（需登录）", description = "kite-player 自定义数据源")
public class MusicPlayerController
{
    private final MusicCatalogService catalogService;

    public MusicPlayerController(MusicCatalogService catalogService)
    {
        this.catalogService = catalogService;
    }

    @GetMapping("/playlists/{playlistId}")
    @Operation(summary = "歌单详情（含曲目与签名播放地址，最多 1000 首）")
    public R<MusicPlaylistVO> playlist(@PathVariable String playlistId)
    {
        return R.ok(catalogService.userPlaylist(SecurityUtils.getUserId(), playlistId));
    }

    @GetMapping("/tracks/{songId}")
    @Operation(summary = "单曲详情（含签名播放地址）")
    public R<MusicTrackVO> track(@PathVariable String songId,
            @RequestParam(defaultValue = "false") boolean checkPlayback,
            @RequestParam(required = false) String quality)
    {
        Long userId = SecurityUtils.getUserId();
        return R.ok(checkPlayback ? catalogService.checkedUserTrack(userId, songId, quality) : catalogService.userTrack(userId, songId));
    }

    @GetMapping("/tracks/{songId}/lyrics")
    @Operation(summary = "歌词（原文/翻译/音译/逐字合并）")
    public R<MusicLyricsVO> lyrics(@PathVariable String songId)
    {
        return R.ok(catalogService.lyrics(songId));
    }
}
