package com.lxq.cloud.module.music.controller;

import com.lxq.cloud.module.music.service.MusicAccountService;
import com.lxq.cloud.module.music.service.MusicCatalogService;
import com.lxq.cloud.module.music.vo.MusicAccountVO;
import com.lxq.cloud.module.music.vo.MusicMembershipVO;
import com.lxq.cloud.module.music.vo.MusicPlaylistVO;
import com.lxq.cloud.module.music.vo.MusicQrcodeCheckVO;
import com.lxq.cloud.module.music.vo.MusicQrcodeVO;
import com.lxq.cloud.module.music.vo.MusicSearchVO;
import com.lxq.cloud.module.music.vo.MusicTrackVO;
import com.lxq.common.core.domain.R;
import com.lxq.common.security.annotation.RequiresLogin;
import com.lxq.common.security.utils.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 门户云音乐页：平台账号绑定、搜索、推荐、榜单、专辑、歌手、每日推荐、私人 FM、我的歌单、红心。
 *
 * <p>provider 参数为平台编码（netease / qq / kugou …），留空即默认平台；带 ID 的接口按 ID 前缀自动路由。</p>
 *
 * @author lxq
 */
@RestController
@RequestMapping("/api/music")
@RequiresLogin
@Tag(name = "云音乐（需登录）", description = "平台账号绑定与音乐浏览")
public class MusicController
{
    private final MusicAccountService accountService;

    private final MusicCatalogService catalogService;

    public MusicController(MusicAccountService accountService, MusicCatalogService catalogService)
    {
        this.accountService = accountService;
        this.catalogService = catalogService;
    }

    // ============ 账号绑定 ============

    @GetMapping("/account")
    @Operation(summary = "我在某平台的绑定状态")
    public R<MusicAccountVO> account(@RequestParam(required = false) String provider)
    {
        return R.ok(accountService.current(SecurityUtils.getUserId(), provider));
    }

    @GetMapping("/account/membership")
    @Operation(summary = "我的音乐会员状态及到期时间")
    public R<MusicMembershipVO> membership(@RequestParam(required = false) String provider)
    {
        return R.ok(accountService.membership(SecurityUtils.getUserId(), provider));
    }

    @PostMapping("/account/qrcode")
    @Operation(summary = "获取扫码登录二维码（5 分钟有效）")
    public R<MusicQrcodeVO> qrcode(@RequestParam(required = false) String provider)
    {
        return R.ok(accountService.startQrLogin(SecurityUtils.getUserId(), provider));
    }

    @GetMapping("/account/qrcode/check")
    @Operation(summary = "轮询扫码状态（约 2 秒一次；CONFIRMED 即绑定完成）")
    public R<MusicQrcodeCheckVO> checkQrcode(@RequestParam String key, @RequestParam(required = false) String provider)
    {
        return R.ok(accountService.checkQrLogin(SecurityUtils.getUserId(), provider, key));
    }

    @PostMapping("/account/refresh")
    @Operation(summary = "刷新平台登录态")
    public R<MusicAccountVO> refresh(@RequestParam(required = false) String provider)
    {
        return R.ok(accountService.refresh(SecurityUtils.getUserId(), provider));
    }

    @DeleteMapping("/account")
    @Operation(summary = "解绑平台账号（删除本地加密凭据并尽力上游登出）")
    public R<Void> unbind(@RequestParam(required = false) String provider)
    {
        accountService.unbind(SecurityUtils.getUserId(), provider);
        return R.ok();
    }

    // ============ 浏览 ============

    @GetMapping("/search")
    @Operation(summary = "搜索（type=song|playlist）")
    public R<MusicSearchVO> search(@RequestParam String keyword,
            @RequestParam(defaultValue = "song") String type,
            @RequestParam(defaultValue = "20") int limit,
            @RequestParam(defaultValue = "0") int offset,
            @RequestParam(required = false) String provider)
    {
        return R.ok(catalogService.search(SecurityUtils.getUserId(), keyword, type, limit, offset, provider));
    }

    @GetMapping("/suggest")
    @Operation(summary = "搜索联想词")
    public R<List<String>> suggest(@RequestParam String keyword, @RequestParam(required = false) String provider)
    {
        return R.ok(catalogService.suggest(keyword, provider));
    }

    @GetMapping("/hot")
    @Operation(summary = "热搜词")
    public R<List<Map<String, Object>>> hot(@RequestParam(required = false) String provider)
    {
        return R.ok(catalogService.hotKeywords(provider));
    }

    @GetMapping("/recommend/playlists")
    @Operation(summary = "推荐歌单（热门）")
    public R<List<MusicPlaylistVO>> recommendPlaylists(@RequestParam(defaultValue = "12") int limit,
            @RequestParam(required = false) String provider)
    {
        return R.ok(catalogService.recommendPlaylists(limit, provider));
    }

    @GetMapping("/recommend/new-songs")
    @Operation(summary = "新歌速递")
    public R<List<MusicTrackVO>> newSongs(@RequestParam(defaultValue = "10") int limit,
            @RequestParam(required = false) String provider)
    {
        return R.ok(catalogService.newSongs(SecurityUtils.getUserId(), limit, provider));
    }

    @GetMapping("/toplists")
    @Operation(summary = "排行榜（歌单形态，点开按歌单读取）")
    public R<List<MusicPlaylistVO>> toplists(@RequestParam(required = false) String provider)
    {
        return R.ok(catalogService.toplists(provider));
    }

    @GetMapping("/albums/{albumId}")
    @Operation(summary = "专辑详情与曲目")
    public R<MusicPlaylistVO> album(@PathVariable String albumId)
    {
        return R.ok(catalogService.album(SecurityUtils.getUserId(), albumId));
    }

    @GetMapping("/artists/{artistId}/top")
    @Operation(summary = "歌手热门歌曲")
    public R<List<MusicTrackVO>> artistTop(@PathVariable String artistId)
    {
        return R.ok(catalogService.artistTopSongs(SecurityUtils.getUserId(), artistId));
    }

    @GetMapping("/recommend/daily")
    @Operation(summary = "每日推荐歌曲（需绑定）")
    public R<List<MusicTrackVO>> daily(@RequestParam(required = false) String provider)
    {
        return R.ok(catalogService.dailyRecommend(SecurityUtils.getUserId(), provider));
    }

    @GetMapping("/recommend/daily-playlists")
    @Operation(summary = "每日推荐歌单（需绑定）")
    public R<List<MusicPlaylistVO>> dailyPlaylists(@RequestParam(required = false) String provider)
    {
        return R.ok(catalogService.dailyPlaylists(SecurityUtils.getUserId(), provider));
    }

    @GetMapping("/fm")
    @Operation(summary = "私人 FM（需绑定，每次返回一小批）")
    public R<List<MusicTrackVO>> fm(@RequestParam(required = false) String provider)
    {
        return R.ok(catalogService.personalFm(SecurityUtils.getUserId(), provider));
    }

    @GetMapping("/me/playlists")
    @Operation(summary = "我的歌单（filter=all|created|subscribed，需绑定）")
    public R<Map<String, Object>> myPlaylists(@RequestParam(defaultValue = "all") String filter,
            @RequestParam(defaultValue = "50") int limit,
            @RequestParam(defaultValue = "0") int offset,
            @RequestParam(required = false) String provider)
    {
        return R.ok(catalogService.myPlaylists(SecurityUtils.getUserId(), filter, limit, offset, provider));
    }

    @GetMapping("/me/liked")
    @Operation(summary = "我喜欢的歌曲 ID 集合（需绑定）")
    public R<List<String>> liked(@RequestParam(required = false) String provider)
    {
        return R.ok(catalogService.likedSongIds(SecurityUtils.getUserId(), provider));
    }

    @PostMapping("/songs/{songId}/like")
    @Operation(summary = "喜欢/取消喜欢（body: {like: true|false}，需绑定对应平台）")
    public R<Map<String, Boolean>> like(@PathVariable String songId, @RequestBody Map<String, Boolean> body)
    {
        boolean like = body == null || !Boolean.FALSE.equals(body.get("like"));
        return R.ok(Map.of("liked", catalogService.like(SecurityUtils.getUserId(), songId, like)));
    }
}
