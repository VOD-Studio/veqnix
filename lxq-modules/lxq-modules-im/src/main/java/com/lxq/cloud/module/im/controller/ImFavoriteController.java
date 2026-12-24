package com.lxq.cloud.module.im.controller;

import com.lxq.cloud.module.im.dto.CreateImFavoriteRequest;
import com.lxq.cloud.module.im.service.ImFavoriteService;
import com.lxq.cloud.module.im.vo.ImMessageFavoriteVO;
import com.lxq.cloud.module.im.vo.ImPageResult;
import com.lxq.common.core.domain.R;
import com.lxq.common.security.annotation.RequiresLogin;
import com.lxq.common.security.utils.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/im/favorites")
@RequiresLogin
@RequiredArgsConstructor
@Tag(name = "即时聊天消息收藏")
public class ImFavoriteController
{
    private final ImFavoriteService favoriteService;

    @PostMapping
    @Operation(summary = "收藏一条消息")
    public R<ImMessageFavoriteVO> add(@RequestBody CreateImFavoriteRequest request)
    {
        return R.ok(favoriteService.add(SecurityUtils.getUserId(), request));
    }

    @GetMapping
    @Operation(summary = "分页查询我的消息收藏")
    public R<ImPageResult<ImMessageFavoriteVO>> list(@RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "20") long pageSize, @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Integer sourceType)
    {
        return R.ok(favoriteService.list(SecurityUtils.getUserId(), pageNum, pageSize, keyword, sourceType));
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "删除我的消息收藏")
    public R<Void> delete(@PathVariable Long id)
    {
        favoriteService.delete(SecurityUtils.getUserId(), id);
        return R.ok();
    }
}
