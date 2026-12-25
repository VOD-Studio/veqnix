package com.lxq.cloud.module.forum.vo;

/** 点赞操作后的结果。 */
public record ForumLikeVO(Long postId, boolean liked, int likeCount)
{
}
