package com.lxq.cloud.module.forum.controller;

import com.lxq.cloud.module.forum.dto.ForumPostCreateRequest;
import com.lxq.cloud.module.forum.service.ForumCommentService;
import com.lxq.cloud.module.forum.service.ForumPostService;
import com.lxq.cloud.module.forum.vo.ForumCommentVO;
import com.lxq.cloud.module.forum.vo.ForumPageResult;
import com.lxq.cloud.module.forum.vo.ForumPostVO;
import com.lxq.common.core.domain.R;
import com.lxq.common.security.annotation.RequiresLogin;
import com.lxq.common.security.annotation.RequiresPermissions;
import com.lxq.common.security.utils.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 后台帖子管理接口（后台「论坛管理」页面）：论坛管理员可查看全部帖子、
 * 编辑/删除任意帖子（不限作者）。权限由 forum:post:* 控制，
 * 与门户接口（/forum/browse/** 匿名只读、/forum/posts 作者限定）分径。
 * 刻意不加 @Log 之外的正文字段，帖子正文不进操作日志正文（与 IM 审计同款取舍）。
 *
 * @author lxq
 */
@RestController
@RequestMapping("/admin/posts")
@RequiresLogin
@RequiredArgsConstructor
@Tag(name = "论坛帖子管理（后台）", description = "全部帖子查看/编辑/删除，论坛管理员角色")
public class ForumAdminController
{
    private final ForumPostService postService;
    private final ForumCommentService commentService;

    @GetMapping
    @RequiresPermissions("forum:post:list")
    @Operation(summary = "分页查询全部帖子（含已删可选，作者/关键词过滤）")
    public R<ForumPageResult<ForumPostVO>> list(
            @RequestParam(required = false) String kw,
            @RequestParam(required = false) Long userId,
            @RequestParam(defaultValue = "false") boolean includeDeleted,
            @RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "10") long pageSize)
    {
        return R.ok(postService.adminPage(pageNum, pageSize, kw, userId, includeDeleted));
    }

    @GetMapping("/{postId}")
    @RequiresPermissions("forum:post:query")
    @Operation(summary = "帖子详情（含已删帖与被删作者）")
    public R<ForumPostVO> detail(@PathVariable Long postId)
    {
        return R.ok(postService.adminDetail(postId));
    }

    @GetMapping("/{postId}/edit")
    @RequiresPermissions("forum:post:edit")
    @Operation(summary = "加载可编辑帖子的完整正文")
    public R<ForumPostVO> editDetail(@PathVariable Long postId)
    {
        return R.ok(postService.detail(postId));
    }

    @GetMapping("/{postId}/comments")
    @RequiresPermissions("forum:post:query")
    @Operation(summary = "帖子评论分页（两层结构，按楼层升序）")
    public R<ForumPageResult<ForumCommentVO>> comments(
            @PathVariable Long postId,
            @RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "10") long pageSize)
    {
        return R.ok(commentService.adminPage(postId, pageNum, pageSize));
    }

    @PutMapping("/{postId}")
    @RequiresPermissions("forum:post:edit")
    @Operation(summary = "编辑任意帖子（标题/正文/附件全量替换）")
    public R<ForumPostVO> edit(@PathVariable Long postId, @Valid @RequestBody ForumPostCreateRequest request)
    {
        return R.ok(postService.adminUpdate(SecurityUtils.getUserId(), postId, request));
    }

    @DeleteMapping("/{postId}")
    @RequiresPermissions("forum:post:remove")
    @Operation(summary = "删除任意帖子（逻辑删除）")
    public R<Void> remove(@PathVariable Long postId)
    {
        postService.adminDelete(SecurityUtils.getUserId(), postId);
        return R.ok();
    }
}
