package com.lxq.cloud.module.im.service;

import java.util.List;
import java.util.regex.Pattern;

import com.lxq.cloud.module.im.entity.ImStickerFavorite;
import com.lxq.cloud.module.im.mapper.ImStickerFavoriteMapper;
import com.lxq.common.core.exception.ServiceException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 自定义表情收藏服务（云同步，跨设备一致）。
 *
 * @author lxq
 */
@Service
@RequiredArgsConstructor
public class ImStickerFavoriteService
{
    /** 每人收藏上限 */
    private static final int MAX_FAVORITES = 60;

    /** 与消息媒体 content 的 url 段保持同一约束（/file/statics/ 相对路径）。
     *  路径段字符约束复用 ImMessageContentValidator.MEDIA_PATH_CLASS：收藏上传图当表情时
     *  basename 可能含空格/中文（文件服务保留原文件名），不得做字符集白名单。 */
    private static final Pattern URL_PATTERN = Pattern.compile(
            "^/file/statics/" + ImMessageContentValidator.MEDIA_PATH_CLASS + "{1,180}$");

    private final ImStickerFavoriteMapper favoriteMapper;

    public List<ImStickerFavorite> list(Long userId)
    {
        return favoriteMapper.listByUser(userId);
    }

    /** 收藏一张表情；已在收藏中时幂等返回。 */
    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public void add(Long userId, String rawUrl)
    {
        String url = normalize(rawUrl);
        if (favoriteMapper.countByUserAndUrl(userId, url) == 0
                && favoriteMapper.countByUser(userId) >= MAX_FAVORITES)
        {
            throw new ServiceException("收藏表情最多 " + MAX_FAVORITES + " 张，请先清理");
        }
        favoriteMapper.insertIgnore(userId, url);
    }

    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public void remove(Long userId, String rawUrl)
    {
        String url = normalize(rawUrl);
        favoriteMapper.deleteByUserAndUrl(userId, url);
    }

    private String normalize(String rawUrl)
    {
        if (rawUrl == null)
        {
            throw new ServiceException("表情地址不能为空");
        }
        String url = rawUrl.strip();
        if (!URL_PATTERN.matcher(url).matches())
        {
            throw new ServiceException("表情地址不合法");
        }
        return url;
    }
}
