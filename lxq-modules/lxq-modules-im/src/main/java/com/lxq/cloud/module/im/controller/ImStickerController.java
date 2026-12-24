package com.lxq.cloud.module.im.controller;

import java.io.IOException;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import com.lxq.cloud.module.im.entity.ImStickerFavorite;
import com.lxq.cloud.module.im.service.ImStickerFavoriteService;
import com.lxq.cloud.module.im.vo.ImStickerVO;
import com.lxq.common.core.domain.R;
import com.lxq.common.security.annotation.RequiresLogin;
import com.lxq.common.security.utils.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 内置表情包接口（聊天大表情，客户端点击直发 msgType=2 图片消息）+ 自定义表情收藏（云同步）。
 * 表情资源打包在应用 classpath:/stickers/（Twemoji 13.1.0，CC-BY 4.0，
 * https://github.com/jdecked/twemoji），由 file 模块静态映射对外提供。
 *
 * @author lxq
 */
@RestController
@RequestMapping("/api/im/stickers")
@RequiresLogin
@RequiredArgsConstructor
@Tag(name = "即时聊天表情包", description = "内置大表情列表与自定义表情收藏")
public class ImStickerController
{
    /** /file/statics/stickers/ —— 与 ImMessageService 媒体 content 正则、file 模块静态映射保持一致 */
    private static final String STICKER_URL_PREFIX = "/file/statics/stickers/";

    private final ImStickerFavoriteService favoriteService;

    private static volatile List<ImStickerVO> catalog;

    @GetMapping
    @Operation(summary = "查询内置表情包列表")
    public R<List<ImStickerVO>> stickers()
    {
        return R.ok(catalog());
    }

    @GetMapping("/favorites")
    @Operation(summary = "查询我的自定义表情收藏")
    public R<List<ImStickerVO>> favorites()
    {
        List<ImStickerVO> result = favoriteService.list(SecurityUtils.getUserId()).stream()
                .map(item -> new ImStickerVO(nameOf(item.getUrl()), item.getUrl()))
                .toList();
        return R.ok(result);
    }

    @PostMapping("/favorites")
    @Operation(summary = "收藏一张自定义表情（url 为 /file/statics/... 消息媒体地址）")
    public R<Void> addFavorite(@RequestBody FavoriteRequest request)
    {
        favoriteService.add(SecurityUtils.getUserId(), request == null ? null : request.getUrl());
        return R.ok();
    }

    @DeleteMapping("/favorites")
    @Operation(summary = "取消收藏自定义表情")
    public R<Void> removeFavorite(@RequestParam String url)
    {
        favoriteService.remove(SecurityUtils.getUserId(), url);
        return R.ok();
    }

    /** url 取文件名部分作为展示名 */
    private static String nameOf(String url)
    {
        int slash = url.lastIndexOf('/');
        String file = slash >= 0 ? url.substring(slash + 1) : url;
        int dot = file.lastIndexOf('.');
        return dot > 0 ? file.substring(0, dot) : file;
    }

    /** classpath 扫描一次后缓存；资源缺失（如模块独立运行）时返回空列表，不影响其它接口 */
    private static List<ImStickerVO> catalog()
    {
        if (catalog == null)
        {
            synchronized (ImStickerController.class)
            {
                if (catalog == null)
                {
                    try
                    {
                        Resource[] resources = new PathMatchingResourcePatternResolver()
                                .getResources("classpath:/stickers/*.png");
                        catalog = Arrays.stream(resources)
                                .map(Resource::getFilename)
                                .filter(name -> name != null && !name.isEmpty())
                                .sorted(Comparator.naturalOrder())
                                .map(name -> new ImStickerVO(
                                        name.substring(0, name.lastIndexOf('.')),
                                        STICKER_URL_PREFIX + name))
                                .toList();
                    }
                    catch (IOException e)
                    {
                        catalog = List.of();
                    }
                }
            }
        }
        return catalog;
    }

    /** 收藏请求体 */
    @lombok.Data
    public static class FavoriteRequest
    {
        /** 表情地址（/file/statics/...） */
        private String url;
    }
}
