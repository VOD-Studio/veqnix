package com.lxq.cloud.module.music.controller;

import com.lxq.cloud.module.music.service.MusicCatalogService;
import com.lxq.cloud.module.music.vo.MusicLyricsVO;
import com.lxq.cloud.module.music.vo.MusicPlaylistVO;
import com.lxq.cloud.module.music.vo.MusicPortalConfigVO;
import com.lxq.cloud.module.music.vo.MusicProviderVO;
import com.lxq.cloud.module.music.vo.MusicTrackVO;
import com.lxq.common.core.domain.R;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 门户播放器匿名数据源（security.ignore.whites 白名单 /api/music/public/**，只读）。
 *
 * <p>范围收窄到后台启用的站点歌单及其曲目，白名单命中即不注入身份——这里绝不能放任何写操作或账号相关端点。</p>
 *
 * @author lxq
 */
@RestController
@RequestMapping("/api/music/public")
@Tag(name = "云音乐（匿名）", description = "门户播放器启动配置与站点歌单只读数据")
public class MusicPublicController
{
    private final MusicCatalogService catalogService;

    public MusicPublicController(MusicCatalogService catalogService)
    {
        this.catalogService = catalogService;
    }

    @GetMapping("/config")
    @Operation(summary = "播放器启动配置（是否接入、站点歌单）")
    public R<MusicPortalConfigVO> config()
    {
        return R.ok(catalogService.portalConfig());
    }

    @GetMapping("/providers")
    @Operation(summary = "已开启的音乐平台及其能力（前端据此显隐入口）")
    public R<List<MusicProviderVO>> providers()
    {
        return R.ok(catalogService.providers(false));
    }

    @GetMapping("/playlists/{playlistId}")
    @Operation(summary = "站点歌单详情（含曲目与签名播放地址）")
    public R<MusicPlaylistVO> playlist(@PathVariable String playlistId)
    {
        return R.ok(catalogService.publicPlaylist(playlistId));
    }

    @GetMapping("/tracks/{songId}")
    @Operation(summary = "站点歌单内单曲（播放链接过期时播放器重取）")
    public R<MusicTrackVO> track(@PathVariable String songId)
    {
        return R.ok(catalogService.publicTrack(songId));
    }

    @GetMapping("/tracks/{songId}/lyrics")
    @Operation(summary = "站点歌单内单曲歌词")
    public R<MusicLyricsVO> lyrics(@PathVariable String songId)
    {
        return R.ok(catalogService.publicLyrics(songId));
    }
}
