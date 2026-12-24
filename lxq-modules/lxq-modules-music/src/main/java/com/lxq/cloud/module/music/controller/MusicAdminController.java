package com.lxq.cloud.module.music.controller;

import com.lxq.cloud.module.music.config.MusicProperties;
import com.lxq.cloud.module.music.dto.MusicSitePlaylistSaveRequest;
import com.lxq.cloud.module.music.entity.MusicAccount;
import com.lxq.cloud.module.music.provider.MusicProviderRegistry;
import com.lxq.cloud.module.music.provider.MusicQuality;
import com.lxq.cloud.module.music.service.MusicAccountService;
import com.lxq.cloud.module.music.service.MusicCatalogService;
import com.lxq.cloud.module.music.service.MusicSitePlaylistService;
import com.lxq.cloud.module.music.vo.MusicAccountAdminVO;
import com.lxq.cloud.module.music.vo.MusicPageResult;
import com.lxq.cloud.module.music.vo.MusicPlaylistVO;
import com.lxq.cloud.module.music.vo.MusicSearchVO;
import com.lxq.cloud.module.music.vo.MusicServiceStatusVO;
import com.lxq.cloud.module.music.vo.MusicSitePlaylistVO;
import com.lxq.common.core.domain.R;
import com.lxq.common.log.annotation.Log;
import com.lxq.common.log.enums.BusinessType;
import com.lxq.common.security.annotation.Logical;
import com.lxq.common.security.annotation.RequiresLogin;
import com.lxq.common.security.annotation.RequiresPermissions;
import com.lxq.common.security.utils.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 后台音乐管理：平台状态、站点歌单、曲库检索、平台账号绑定审计。
 *
 * @author lxq
 */
@RestController
@RequestMapping("/api/music/admin")
@RequiresLogin
@Tag(name = "后台音乐管理", description = "站点歌单/曲库检索/平台账号绑定")
public class MusicAdminController
{
    private final MusicSitePlaylistService sitePlaylistService;

    private final MusicAccountService accountService;

    private final MusicCatalogService catalogService;

    private final MusicProviderRegistry registry;

    private final MusicProperties properties;

    public MusicAdminController(MusicSitePlaylistService sitePlaylistService, MusicAccountService accountService,
            MusicCatalogService catalogService, MusicProviderRegistry registry, MusicProperties properties)
    {
        this.sitePlaylistService = sitePlaylistService;
        this.accountService = accountService;
        this.catalogService = catalogService;
        this.registry = registry;
        this.properties = properties;
    }

    @GetMapping("/status")
    @RequiresPermissions(value = { "music:playlist:list", "music:library:list", "music:account:list" }, logical = Logical.OR)
    @Operation(summary = "各平台连通性与统计")
    public R<MusicServiceStatusVO> status()
    {
        MusicServiceStatusVO vo = new MusicServiceStatusVO();
        vo.setEnabled(registry.anyEnabled());
        vo.setCredentialKeyConfigured(accountService.credentialKeyConfigured());
        vo.setQuality(MusicQuality.normalize(properties.getQuality()));
        vo.setProviders(catalogService.providers(true));
        vo.setBoundAccounts(accountService.countByStatus(MusicAccount.STATUS_ACTIVE));
        vo.setExpiredAccounts(accountService.countByStatus(MusicAccount.STATUS_EXPIRED));
        vo.setEnabledPlaylists(sitePlaylistService.countEnabled());
        return R.ok(vo);
    }

    // ============ 站点歌单 ============

    @GetMapping("/playlists")
    @RequiresPermissions("music:playlist:list")
    @Operation(summary = "站点歌单分页")
    public R<MusicPageResult<MusicSitePlaylistVO>> playlists(@RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "10") long pageSize,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Integer enabled,
            @RequestParam(required = false) String provider)
    {
        return R.ok(sitePlaylistService.adminPage(pageNum, pageSize, keyword, enabled, provider));
    }

    @PostMapping("/playlists")
    @RequiresPermissions("music:playlist:add")
    @Log(title = "站点歌单", businessType = BusinessType.INSERT)
    @Operation(summary = "新增站点歌单（自动同步名称/封面/曲目数）")
    public R<MusicSitePlaylistVO> createPlaylist(@Valid @RequestBody MusicSitePlaylistSaveRequest request)
    {
        return R.ok(sitePlaylistService.create(request));
    }

    @PutMapping("/playlists/{id}")
    @RequiresPermissions("music:playlist:edit")
    @Log(title = "站点歌单", businessType = BusinessType.UPDATE)
    @Operation(summary = "修改站点歌单")
    public R<MusicSitePlaylistVO> updatePlaylist(@PathVariable Long id,
            @Valid @RequestBody MusicSitePlaylistSaveRequest request)
    {
        return R.ok(sitePlaylistService.update(id, request));
    }

    @PostMapping("/playlists/{id}/sync")
    @RequiresPermissions("music:playlist:edit")
    @Operation(summary = "从平台重新同步歌单信息")
    public R<MusicSitePlaylistVO> syncPlaylist(@PathVariable Long id)
    {
        return R.ok(sitePlaylistService.sync(id));
    }

    @DeleteMapping("/playlists/{ids}")
    @RequiresPermissions("music:playlist:remove")
    @Log(title = "站点歌单", businessType = BusinessType.DELETE)
    @Operation(summary = "删除站点歌单")
    public R<Void> deletePlaylists(@PathVariable List<Long> ids)
    {
        sitePlaylistService.delete(ids);
        return R.ok();
    }

    // ============ 曲库检索 ============

    @GetMapping("/library/search")
    @RequiresPermissions("music:library:list")
    @Operation(summary = "检索曲库（type=song|playlist；以管理员自己的绑定或匿名身份）")
    public R<MusicSearchVO> search(@RequestParam String keyword,
            @RequestParam(defaultValue = "song") String type,
            @RequestParam(defaultValue = "20") int limit,
            @RequestParam(defaultValue = "0") int offset,
            @RequestParam(required = false) String provider)
    {
        return R.ok(catalogService.search(SecurityUtils.getUserId(), keyword, type, limit, offset, provider));
    }

    @GetMapping("/library/playlists/{playlistId}")
    @RequiresPermissions("music:library:list")
    @Operation(summary = "预览歌单曲目")
    public R<MusicPlaylistVO> previewPlaylist(@PathVariable String playlistId)
    {
        return R.ok(catalogService.userPlaylist(SecurityUtils.getUserId(), playlistId));
    }

    // ============ 账号绑定 ============

    @GetMapping("/accounts")
    @RequiresPermissions("music:account:list")
    @Operation(summary = "平台账号绑定分页（status：0 正常 2 已失效）")
    public R<MusicPageResult<MusicAccountAdminVO>> accounts(@RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "10") long pageSize,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String provider)
    {
        return R.ok(accountService.adminPage(pageNum, pageSize, keyword, status, provider));
    }

    @DeleteMapping("/accounts/{ids}")
    @RequiresPermissions("music:account:remove")
    @Log(title = "音乐平台账号绑定", businessType = BusinessType.DELETE)
    @Operation(summary = "强制解绑（删除加密凭据并尽力上游登出）")
    public R<Void> unbind(@PathVariable List<Long> ids)
    {
        accountService.adminUnbind(ids);
        return R.ok();
    }
}
