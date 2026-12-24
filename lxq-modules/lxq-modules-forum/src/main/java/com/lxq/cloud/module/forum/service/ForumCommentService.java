package com.lxq.cloud.module.forum.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.forum.dto.ForumCommentCreateRequest;
import com.lxq.cloud.module.forum.entity.ForumComment;
import com.lxq.cloud.module.forum.entity.ForumPost;
import com.lxq.cloud.module.forum.mapper.ForumCommentMapper;
import com.lxq.cloud.module.forum.mapper.ForumPostMapper;
import com.lxq.cloud.module.forum.vo.ForumAttachment;
import com.lxq.cloud.module.forum.vo.ForumCommentVO;
import com.lxq.cloud.module.forum.vo.ForumPageResult;
import com.lxq.common.core.event.UserModifiedEvent;
import com.lxq.common.core.exception.ServiceException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * 论坛评论服务（两层结构，抖音式：楼层评论 + 层内回复，回复的回复仍挂同一根，最深两层）。
 *
 * <p>楼层分配：顶层评论事务内先 UPDATE 帖子行（comment_count+1）持锁串行化同帖并发，
 * 再取 MAX(floor)+1 落库；(post_id, floor) 唯一键兜底（回复 floor 为 NULL 不占楼不受约束）。
 * 删除为逻辑删除：删回复只减 1；删楼层级联删其下全部回复并按实际条数递减。
 *
 * @author lxq
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ForumCommentService
{
    private static final int MAX_PAGE_SIZE = 100;

    private final ForumCommentMapper commentMapper;
    private final ForumPostMapper postMapper;
    private final ForumAttachmentValidator attachmentValidator;
    private final ObjectMapper objectMapper;
    private final ApplicationEventPublisher eventPublisher;

    /** 帖子评论分页（按楼层升序，层内回复随楼层批量返回） */
    public ForumPageResult<ForumCommentVO> page(Long postId, long pageNum, long pageSize)
    {
        requireValidPost(postId);
        return doCommentPage(postId, pageNum, pageSize);
    }

    /**
     * 按 ID 取单条评论（AI 删除预览校验用）：仅读库，不触发计数变化；
     * 权限校验（评论作者/帖子作者）由调用方结合帖子归属执行。
     */
    public ForumCommentVO detail(Long commentId)
    {
        if (commentId == null || commentId <= 0)
        {
            throw new ServiceException("评论ID不合法");
        }
        ForumCommentVO view = commentMapper.selectCommentById(commentId);
        if (view == null)
        {
            throw new ServiceException("评论不存在或已删除");
        }
        fillAttachments(view);
        return view;
    }

    /** 后台评论分页：不校验帖子是否已删（已删帖的评论也可查） */
    public ForumPageResult<ForumCommentVO> adminPage(Long postId, long pageNum, long pageSize)
    {
        if (postId == null || postId <= 0)
        {
            throw new ServiceException("帖子ID不合法");
        }
        return doCommentPage(postId, pageNum, pageSize);
    }

    private ForumPageResult<ForumCommentVO> doCommentPage(Long postId, long pageNum, long pageSize)
    {
        long safePageNum = Math.max(1, pageNum);
        long safePageSize = Math.min(MAX_PAGE_SIZE, Math.max(1, pageSize));
        Page<ForumCommentVO> page = commentMapper.selectCommentPage(new Page<>(safePageNum, safePageSize), postId);
        fillReplies(page.getRecords());
        return new ForumPageResult<>(page.getRecords(), page.getTotal(), page.getCurrent(), page.getSize(),
                page.getCurrent() < page.getPages());
    }

    /** 评论：内容与图片至少一项非空；指定 replyToCommentId 即层内回复（不占新楼） */
    @Transactional(value = "forumTransactionManager", rollbackFor = Exception.class)
    public ForumCommentVO create(Long userId, String username, Long postId, ForumCommentCreateRequest request)
    {
        if (userId == null)
        {
            throw new ServiceException("登录状态无效");
        }
        requireValidPost(postId);
        String content = ForumContent.normalize(request.getContent(), "评论内容");
        List<ForumAttachment> attachments = attachmentValidator.validate(request.getAttachments(), false);
        if (content.isEmpty() && attachments.isEmpty())
        {
            throw new ServiceException("评论内容与图片至少填写一项");
        }

        ForumComment replyTarget = null;
        if (request.getReplyToCommentId() != null)
        {
            replyTarget = commentMapper.selectById(request.getReplyToCommentId());
            if (replyTarget == null || !"0".equals(replyTarget.getDelFlag())
                    || !Objects.equals(replyTarget.getPostId(), postId))
            {
                throw new ServiceException("回复的评论不存在");
            }
        }

        // 先锁帖子行（评论数+1），顶层评论再取楼层，避免同帖并发取到重号
        if (postMapper.changeCommentCount(postId, 1) != 1)
        {
            throw new ServiceException("帖子已删除或状态已变化，评论失败");
        }
        ForumComment comment = new ForumComment();
        comment.setPostId(postId);
        comment.setUserId(userId);
        if (replyTarget == null)
        {
            // 顶层评论：占一个新楼层
            comment.setFloor(commentMapper.selectMaxFloor(postId) + 1);
        }
        else
        {
            // 层内回复：不占楼；不管回复的是楼层还是某条回复，都挂到该层根上（最深两层）
            comment.setRootCommentId(replyTarget.getRootCommentId() != null
                    ? replyTarget.getRootCommentId() : replyTarget.getCommentId());
            comment.setReplyToCommentId(replyTarget.getCommentId());
            comment.setReplyToUserId(replyTarget.getUserId());
        }
        comment.setContent(content);
        comment.setAttachments(toJson(attachments));
        comment.setDelFlag("0");
        comment.setCreateBy(username);
        if (commentMapper.insert(comment) != 1)
        {
            throw new ServiceException("评论发送失败，请重试");
        }

        ForumCommentVO view = commentMapper.selectCommentById(comment.getCommentId());
        if (view == null)
        {
            throw new ServiceException("评论发送失败，请重试");
        }
        fillAttachments(view);
        // 新回复的回显不重复带 replies 列表，前端按 rootCommentId 挂回所属楼层
        view.setReplyCount(0);
        view.setReplies(List.of());
        return view;
    }

    /**
     * 删除评论：评论作者可删自己的评论；帖子作者可删自己帖子下的任何评论。
     * 删楼层（顶层）评论会级联删除其下全部层内回复，计数按实际删除条数递减。
     */
    @Transactional(value = "forumTransactionManager", rollbackFor = Exception.class)
    public void delete(Long userId, Long postId, Long commentId)
    {
        if (userId == null)
        {
            throw new ServiceException("登录状态无效");
        }
        if (postId == null || postId <= 0 || commentId == null || commentId <= 0)
        {
            throw new ServiceException("评论ID不合法");
        }
        ForumComment comment = commentMapper.selectById(commentId);
        if (comment == null || !"0".equals(comment.getDelFlag()))
        {
            throw new ServiceException("评论不存在或已删除");
        }
        if (!Objects.equals(comment.getPostId(), postId))
        {
            throw new ServiceException("评论不属于该帖子");
        }
        ForumPost post = postMapper.selectById(postId);
        boolean commentAuthor = Objects.equals(comment.getUserId(), userId);
        boolean postAuthor = post != null && Objects.equals(post.getUserId(), userId);
        if (!commentAuthor && !postAuthor)
        {
            throw new ServiceException("只有评论作者或帖子作者可以删除该评论");
        }

        // 站内通知：需在级联删除落库前先取存活回复作者（帖子作者删他人评论 / 删楼层连带他人回复）
        publishCommentDeleted(userId, post, comment);

        int removed = 0;
        if (comment.getRootCommentId() == null)
        {
            // 楼层评论：级联删层内回复，计数按 1 + 存活回复数递减
            if (commentMapper.markDeleted(commentId) == 1)
            {
                removed = 1 + commentMapper.markDeletedByRoot(commentId);
            }
        }
        else if (commentMapper.markDeleted(commentId) == 1)
        {
            removed = 1;
        }
        if (removed > 0)
        {
            // 帖子已逻辑删除时计数不回落（changeCommentCount 条件 del_flag='0'），不影响展示
            postMapper.changeCommentCount(postId, -removed);
        }
    }

    /**
     * 发布"评论被他人删除"站内通知事件（监听器统一过滤本人操作），明细带被删内容片段：
     * ① 帖子作者删他人评论 → 通知评论作者；② 删楼层级联删他人回复 → 按作者聚合各自被删回复（去重）。
     */
    private void publishCommentDeleted(Long actorUserId, ForumPost post, ForumComment comment)
    {
        if (post == null || actorUserId == null)
        {
            return;
        }
        String postTitle = post.getTitle() == null ? "" : post.getTitle();
        if (!Objects.equals(actorUserId, comment.getUserId()))
        {
            eventPublisher.publishEvent(UserModifiedEvent.of(actorUserId, comment.getUserId(),
                    UserModifiedEvent.DOMAIN_FORUM_COMMENT, comment.getCommentId(),
                    "删除了你在帖子《" + postTitle + "》下的评论",
                    changesOf(UserModifiedEvent.diff("评论内容", comment.getContent(), "已删除"))));
        }
        if (comment.getRootCommentId() == null)
        {
            Map<Long, String> repliesByAuthor = new LinkedHashMap<>();
            commentMapper.selectRepliesByRootIds(List.of(comment.getCommentId())).forEach(reply -> {
                if (reply.getUserId() == null || Objects.equals(reply.getUserId(), actorUserId)
                        || Objects.equals(reply.getUserId(), comment.getUserId()))
                {
                    return;
                }
                repliesByAuthor.merge(reply.getUserId(), reply.getContent() == null ? "" : reply.getContent(),
                        (a, b) -> a + " ／ " + b);
            });
            repliesByAuthor.forEach((replyAuthor, contents) ->
                    eventPublisher.publishEvent(UserModifiedEvent.of(actorUserId, replyAuthor,
                            UserModifiedEvent.DOMAIN_FORUM_COMMENT, comment.getCommentId(),
                            "删除了你在帖子《" + postTitle + "》下的回复",
                            changesOf(UserModifiedEvent.diff("回复内容", contents, "已删除")))));
        }
    }

    /** 单条 diff 装箱（null 表示无变化） */
    private List<UserModifiedEvent.ChangeItem> changesOf(UserModifiedEvent.ChangeItem item)
    {
        return item == null ? List.of() : List.of(item);
    }

    /** 批量把层内回复挂回各楼层评论（回复按创建时间升序） */
    private void fillReplies(List<ForumCommentVO> floors)
    {
        if (floors == null || floors.isEmpty())
        {
            return;
        }
        List<Long> rootIds = floors.stream().map(ForumCommentVO::getCommentId).toList();
        Map<Long, List<ForumCommentVO>> grouped = commentMapper.selectRepliesByRootIds(rootIds).stream()
                .peek(this::fillAttachments)
                .collect(Collectors.groupingBy(ForumCommentVO::getRootCommentId));
        for (ForumCommentVO floor : floors)
        {
            fillAttachments(floor);
            List<ForumCommentVO> replies = grouped.getOrDefault(floor.getCommentId(), List.of());
            floor.setReplies(replies);
            floor.setReplyCount(replies.size());
        }
    }

    private void requireValidPost(Long postId)
    {
        if (postId == null || postId <= 0)
        {
            throw new ServiceException("帖子ID不合法");
        }
        if (!postMapper.existsActivePost(postId))
        {
            throw new ServiceException("帖子不存在或已删除");
        }
    }

    private void fillAttachments(ForumCommentVO view)
    {
        view.setAttachments(parse(view.getAttachmentsJson()));
    }

    private List<ForumAttachment> parse(String json)
    {
        if (json == null || json.isBlank())
        {
            return List.of();
        }
        try
        {
            return objectMapper.readValue(json,
                    objectMapper.getTypeFactory().constructCollectionType(List.class, ForumAttachment.class));
        }
        catch (Exception exception)
        {
            log.warn("论坛评论附件解析失败：{}", exception.getMessage());
            return List.of();
        }
    }

    private String toJson(List<ForumAttachment> attachments)
    {
        if (attachments.isEmpty())
        {
            return null;
        }
        try
        {
            return objectMapper.writeValueAsString(attachments);
        }
        catch (Exception exception)
        {
            throw new ServiceException("附件数据处理失败，请重试");
        }
    }
}
