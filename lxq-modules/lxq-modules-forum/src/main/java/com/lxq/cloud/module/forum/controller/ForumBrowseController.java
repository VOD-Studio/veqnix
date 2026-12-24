package com.lxq.cloud.module.forum.controller;

import com.lxq.cloud.module.forum.service.ForumCommentService;
import com.lxq.cloud.module.forum.service.ForumPostService;
import com.lxq.cloud.module.forum.vo.ForumCommentVO;
import com.lxq.cloud.module.forum.vo.ForumPageResult;
import com.lxq.cloud.module.forum.vo.ForumPostVO;
import com.lxq.common.core.domain.R;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 论坛浏览接口（匿名，贴吧式游客可看）。
 *
 * <p>⚠️ 整个 /forum/browse/** 已加入 security.ignore.whites 白名单：AuthenticationFilter
 * 命中白名单即跳过 token 注入，因此这里不能出现任何写操作或依赖登录态的端点；
 * 发帖/评论/删除走 /forum/posts、/forum/comments（正常过鉴权链 + @RequiresLogin）。
 *
 * @author lxq
 */
@RestController
@RequestMapping("/browse")
@RequiredArgsConstructor
@Tag(name = "论坛浏览（游客可看）", description = "帖子列表/详情/评论分页，只读免登录")
public class ForumBrowseController
{
    private final ForumPostService postService;
    private final ForumCommentService commentService;

    @GetMapping("/posts")
    @Operation(summary = "分页浏览帖子（可按作者筛选）")
    public R<ForumPageResult<ForumPostVO>> posts(
            @RequestParam(required = false) String kw,
            @RequestParam(required = false) Long userId,
            @RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "10") long pageSize)
    {
        return R.ok(postService.page(userId, pageNum, pageSize, kw));
    }

    @GetMapping("/hot-posts")
    @Operation(summary = "按评论数倒序获取最多十条热门帖子")
    public R<List<ForumPostVO>> hotPosts()
    {
        return R.ok(postService.hotPosts());
    }

    @GetMapping("/posts/{postId}")
    @Operation(summary = "帖子详情")
    public R<ForumPostVO> detail(@PathVariable Long postId)
    {
        return R.ok(postService.detail(postId));
    }

    @GetMapping("/posts/{postId}/comments")
    @Operation(summary = "帖子评论分页（按楼层升序）")
    public R<ForumPageResult<ForumCommentVO>> comments(
            @PathVariable Long postId,
            @RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "10") long pageSize)
    {
        return R.ok(commentService.page(postId, pageNum, pageSize));
    }
}
