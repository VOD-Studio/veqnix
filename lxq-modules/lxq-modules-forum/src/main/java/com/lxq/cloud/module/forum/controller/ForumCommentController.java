package com.lxq.cloud.module.forum.controller;

import com.lxq.cloud.module.forum.dto.ForumCommentCreateRequest;
import com.lxq.cloud.module.forum.service.ForumCommentService;
import com.lxq.cloud.module.forum.vo.ForumCommentVO;
import com.lxq.common.core.domain.R;
import com.lxq.common.security.annotation.RequiresLogin;
import com.lxq.common.security.utils.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * 论坛评论接口（登录）：发评论（可带图）/删评论。
 * 删除权限：评论作者删自己的评论；帖子作者可删自己帖子下的任何评论（服务端判定）。
 *
 * @author lxq
 */
@RestController
@RequiresLogin
@RequiredArgsConstructor
@Tag(name = "论坛评论（需登录）", description = "发评论（支持图片）、删除评论（作者/帖子作者）")
public class ForumCommentController
{
    private final ForumCommentService commentService;

    @PostMapping("/posts/{postId}/comments")
    @Operation(summary = "发表评论（文字+图片，可回复某人）")
    public R<ForumCommentVO> create(@PathVariable Long postId,
            @Valid @RequestBody ForumCommentCreateRequest request)
    {
        return R.ok(commentService.create(SecurityUtils.getUserId(), SecurityUtils.getUsername(), postId, request));
    }

    @DeleteMapping("/posts/{postId}/comments/{commentId}")
    @Operation(summary = "删除评论（评论作者或帖子作者）")
    public R<Void> delete(@PathVariable Long postId, @PathVariable Long commentId)
    {
        commentService.delete(SecurityUtils.getUserId(), postId, commentId);
        return R.ok();
    }
}
