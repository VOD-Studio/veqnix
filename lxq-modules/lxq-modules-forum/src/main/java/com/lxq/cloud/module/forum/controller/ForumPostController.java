package com.lxq.cloud.module.forum.controller;

import com.lxq.cloud.module.forum.dto.ForumPostCreateRequest;
import com.lxq.cloud.module.forum.service.ForumPostService;
import com.lxq.cloud.module.forum.vo.ForumLikeVO;
import com.lxq.cloud.module.forum.vo.ForumPageResult;
import com.lxq.cloud.module.forum.vo.ForumPostVO;
import com.lxq.common.core.domain.R;
import com.lxq.common.security.annotation.RequiresLogin;
import com.lxq.common.security.utils.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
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
 * 论坛帖子接口（登录）：发帖/删帖/我的帖子。
 * 不使用 @Log，避免帖子正文进入操作日志（与 IM 消息接口同款取舍）。
 *
 * @author lxq
 */
@RestController
@RequestMapping("/posts")
@RequiresLogin
@RequiredArgsConstructor
@Tag(name = "论坛帖子（需登录）", description = "发帖、删除自己的帖子、我的帖子")
public class ForumPostController
{
    private final ForumPostService postService;

    @PostMapping
    @Operation(summary = "发帖（文字+图片/视频）")
    public R<ForumPostVO> create(@Valid @RequestBody ForumPostCreateRequest request)
    {
        return R.ok(postService.create(SecurityUtils.getUserId(), SecurityUtils.getUsername(), request));
    }

    @PutMapping("/{postId}")
    @Operation(summary = "编辑自己的帖子（标题/正文/附件全量替换）")
    public R<ForumPostVO> update(@PathVariable Long postId, @Valid @RequestBody ForumPostCreateRequest request)
    {
        return R.ok(postService.update(SecurityUtils.getUserId(), postId, request));
    }

    @DeleteMapping("/{postId}")
    @Operation(summary = "删除自己的帖子")
    public R<Void> delete(@PathVariable Long postId)
    {
        postService.delete(SecurityUtils.getUserId(), postId);
        return R.ok();
    }

    @PutMapping("/{postId}/like")
    @Operation(summary = "点赞（重复点赞不报错）")
    public R<ForumLikeVO> like(@PathVariable Long postId)
    {
        return R.ok(postService.setLiked(SecurityUtils.getUserId(), postId, true));
    }

    @DeleteMapping("/{postId}/like")
    @Operation(summary = "取消点赞")
    public R<ForumLikeVO> unlike(@PathVariable Long postId)
    {
        return R.ok(postService.setLiked(SecurityUtils.getUserId(), postId, false));
    }

    @GetMapping("/likes")
    @Operation(summary = "所给帖子中我点过赞的 ID（一次最多 100 个）")
    public R<List<Long>> likes(@RequestParam List<Long> ids)
    {
        return R.ok(postService.likedPostIds(SecurityUtils.getUserId(), ids));
    }

    @GetMapping("/mine")
    @Operation(summary = "我的帖子分页")
    public R<ForumPageResult<ForumPostVO>> mine(
            @RequestParam(required = false) String kw,
            @RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "10") long pageSize)
    {
        return R.ok(postService.page(SecurityUtils.getUserId(), pageNum, pageSize, kw));
    }
}
