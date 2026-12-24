package com.lxq.cloud.module.music.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lxq.cloud.module.music.dto.MusicSitePlaylistSaveRequest;
import com.lxq.cloud.module.music.entity.MusicSitePlaylist;
import com.lxq.cloud.module.music.provider.MusicCapability;
import com.lxq.cloud.module.music.provider.MusicCredential;
import com.lxq.cloud.module.music.provider.MusicId;
import com.lxq.cloud.module.music.provider.MusicProvider;
import com.lxq.cloud.module.music.provider.MusicProviderException;
import com.lxq.cloud.module.music.provider.MusicProviderRegistry;
import com.lxq.cloud.module.music.vo.MusicPageResult;
import com.lxq.cloud.module.music.vo.MusicPlaylistVO;
import com.lxq.cloud.module.music.vo.MusicSitePlaylistVO;
import com.lxq.common.core.exception.ServiceException;
import com.lxq.common.security.utils.SecurityUtils;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 站点歌单维护。启用的歌单 = 门户悬浮播放器的播放列表 = 匿名访客可播范围（可混排多个平台的歌单）。
 *
 * @author lxq
 */
@Service
public class MusicSitePlaylistService
{
    private final com.lxq.cloud.module.music.mapper.MusicSitePlaylistMapper playlistMapper;

    private final MusicProviderRegistry registry;

    public MusicSitePlaylistService(com.lxq.cloud.module.music.mapper.MusicSitePlaylistMapper playlistMapper,
            MusicProviderRegistry registry)
    {
        this.playlistMapper = playlistMapper;
        this.registry = registry;
    }

    /** 已启用且其平台已开启的歌单（对外 ID，播放器 playlists 顺序） */
    public List<MusicId> enabledPlaylists()
    {
        return playlistMapper.selectList(new LambdaQueryWrapper<MusicSitePlaylist>()
                        .eq(MusicSitePlaylist::getEnabled, 1)
                        .orderByAsc(MusicSitePlaylist::getSort)
                        .orderByAsc(MusicSitePlaylist::getId))
                .stream()
                .filter(p -> registry.isEnabled(p.getProvider()))
                .map(p -> MusicId.of(p.getProvider(), p.getPlaylistId()))
                .toList();
    }

    public boolean isEnabledPlaylist(MusicId id)
    {
        return playlistMapper.selectCount(new LambdaQueryWrapper<MusicSitePlaylist>()
                .eq(MusicSitePlaylist::getProvider, id.provider())
                .eq(MusicSitePlaylist::getPlaylistId, id.rawId())
                .eq(MusicSitePlaylist::getEnabled, 1)) > 0;
    }

    public long countEnabled()
    {
        return playlistMapper.selectCount(new LambdaQueryWrapper<MusicSitePlaylist>().eq(MusicSitePlaylist::getEnabled, 1));
    }

    public MusicPageResult<MusicSitePlaylistVO> adminPage(long pageNum, long pageSize, String keyword, Integer enabled,
            String provider)
    {
        long safePage = Math.max(1, pageNum);
        long safeSize = Math.min(100, Math.max(1, pageSize));
        String kw = keyword == null || keyword.isBlank() ? null : keyword.strip();
        String pv = provider == null || provider.isBlank() ? null : provider.strip();
        LambdaQueryWrapper<MusicSitePlaylist> wrapper = new LambdaQueryWrapper<MusicSitePlaylist>()
                .and(kw != null, w -> w.like(MusicSitePlaylist::getName, kw).or().like(MusicSitePlaylist::getRemark, kw)
                        .or().eq(MusicSitePlaylist::getPlaylistId, kw))
                .eq(enabled != null, MusicSitePlaylist::getEnabled, enabled)
                .eq(pv != null, MusicSitePlaylist::getProvider, pv)
                .orderByAsc(MusicSitePlaylist::getSort)
                .orderByAsc(MusicSitePlaylist::getId);
        Page<MusicSitePlaylist> page = playlistMapper.selectPage(new Page<>(safePage, safeSize), wrapper);
        return new MusicPageResult<>(page.getRecords().stream().map(this::toVO).toList(), page.getTotal(),
                page.getCurrent(), page.getSize(), page.getCurrent() < page.getPages());
    }

    // 不加事务：方法内要先调上游拉歌单元数据（最长数秒到超时），包在事务里会全程占住连接池连接；
    // 落库只有一条 insert/update，单条语句本身原子，无需事务
    public MusicSitePlaylistVO create(MusicSitePlaylistSaveRequest request)
    {
        MusicProvider provider = registry.require(request.getProvider(), MusicCapability.PLAYLIST);
        MusicSitePlaylist entity = new MusicSitePlaylist();
        entity.setProvider(provider.code());
        entity.setPlaylistId(parse(provider, request.getPlaylistId()));
        apply(entity, request);
        fillMeta(provider, entity);
        entity.setCreateBy(SecurityUtils.getUsername());
        entity.setUpdateBy(SecurityUtils.getUsername());
        try
        {
            playlistMapper.insert(entity);
        }
        catch (DuplicateKeyException e)
        {
            throw new ServiceException("该歌单已在站点歌单中");
        }
        return toVO(playlistMapper.selectById(entity.getId()));
    }

    /** 同 create：上游调用不进事务 */
    public MusicSitePlaylistVO update(Long id, MusicSitePlaylistSaveRequest request)
    {
        MusicSitePlaylist entity = requireExisting(id);
        MusicProvider provider = registry.require(request.getProvider() == null || request.getProvider().isBlank()
                ? entity.getProvider() : request.getProvider(), MusicCapability.PLAYLIST);
        String playlistId = parse(provider, request.getPlaylistId());
        boolean changed = !provider.code().equals(entity.getProvider()) || !playlistId.equals(entity.getPlaylistId());
        entity.setProvider(provider.code());
        entity.setPlaylistId(playlistId);
        apply(entity, request);
        if (changed)
        {
            fillMeta(provider, entity);
        }
        entity.setUpdateBy(SecurityUtils.getUsername());
        try
        {
            playlistMapper.updateById(entity);
        }
        catch (DuplicateKeyException e)
        {
            throw new ServiceException("该歌单已在站点歌单中");
        }
        return toVO(playlistMapper.selectById(id));
    }

    /** 同 create：上游调用不进事务 */
    public MusicSitePlaylistVO sync(Long id)
    {
        MusicSitePlaylist entity = requireExisting(id);
        fillMeta(registry.require(entity.getProvider(), MusicCapability.PLAYLIST), entity);
        entity.setUpdateBy(SecurityUtils.getUsername());
        playlistMapper.updateById(entity);
        return toVO(playlistMapper.selectById(id));
    }

    @Transactional(value = "musicTransactionManager", rollbackFor = Exception.class)
    public void delete(List<Long> ids)
    {
        if (ids == null || ids.isEmpty() || ids.stream().anyMatch(i -> i == null || i <= 0))
        {
            throw new ServiceException("请选择要删除的歌单");
        }
        playlistMapper.deleteByIds(ids.stream().distinct().toList());
    }

    private static String parse(MusicProvider provider, String input)
    {
        String id = provider.parsePlaylistInput(input);
        if (id == null)
        {
            throw new ServiceException("无法识别" + provider.displayName() + "歌单，请粘贴歌单 ID 或分享链接");
        }
        return id;
    }

    private void apply(MusicSitePlaylist entity, MusicSitePlaylistSaveRequest request)
    {
        entity.setSort(request.getSort() == null ? 0 : request.getSort());
        entity.setEnabled(request.getEnabled() == null ? 1 : request.getEnabled());
        entity.setRemark(request.getRemark() == null ? null : request.getRemark().strip());
    }

    /** 拉取名称/封面/曲目数快照；歌单不存在直接拒绝保存 */
    private void fillMeta(MusicProvider provider, MusicSitePlaylist entity)
    {
        MusicPlaylistVO meta;
        try
        {
            meta = provider.playlist(entity.getPlaylistId(), 0, MusicCredential.ANONYMOUS);
        }
        catch (MusicProviderException e)
        {
            throw new ServiceException(e.is(MusicProviderException.Reason.NOT_FOUND)
                    ? provider.displayName() + "上不存在该歌单" : e.userMessage());
        }
        entity.setName(truncate(meta.getName(), 200));
        entity.setCoverUrl(truncate(meta.getCover(), 500));
        entity.setTrackCount(meta.getTrackCount());
        entity.setSyncTime(LocalDateTime.now());
    }

    private MusicSitePlaylist requireExisting(Long id)
    {
        MusicSitePlaylist entity = id == null ? null : playlistMapper.selectById(id);
        if (entity == null)
        {
            throw new ServiceException("站点歌单不存在");
        }
        return entity;
    }

    private static String truncate(String value, int max)
    {
        return value != null && value.length() > max ? value.substring(0, max) : value;
    }

    private MusicSitePlaylistVO toVO(MusicSitePlaylist entity)
    {
        MusicSitePlaylistVO vo = new MusicSitePlaylistVO();
        vo.setId(entity.getId());
        vo.setProvider(entity.getProvider());
        vo.setProviderName(registry.isEnabled(entity.getProvider())
                ? registry.require(entity.getProvider()).displayName() : entity.getProvider() + "（未开启）");
        vo.setPlaylistId(entity.getPlaylistId());
        vo.setName(entity.getName());
        vo.setCoverUrl(entity.getCoverUrl());
        vo.setTrackCount(entity.getTrackCount());
        vo.setSort(entity.getSort());
        vo.setEnabled(entity.getEnabled());
        vo.setRemark(entity.getRemark());
        vo.setSyncTime(entity.getSyncTime());
        vo.setCreateTime(entity.getCreateTime());
        vo.setUpdateTime(entity.getUpdateTime());
        return vo;
    }
}
