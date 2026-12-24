package com.lxq.cloud.module.forum.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.forum.dto.ForumPostCreateRequest;
import com.lxq.cloud.module.forum.entity.ForumPost;
import com.lxq.cloud.module.forum.mapper.ForumPostMapper;
import com.lxq.cloud.module.forum.vo.ForumAttachment;
import com.lxq.cloud.module.forum.vo.ForumLikeVO;
import com.lxq.cloud.module.forum.vo.ForumPageResult;
import com.lxq.cloud.module.forum.vo.ForumPostVO;
import com.lxq.common.core.event.UserModifiedEvent;
import com.lxq.common.core.exception.ServiceException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 论坛帖子服务（发帖/浏览/删除）。
 *
 * <p> attachments 列（JSON 数组文本）只在写入端序列化一次、读取端解析一次，解析失败不阻断浏览（容错返回空列表）。
 *
 * @author lxq
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ForumPostService
{
    private static final int MAX_PAGE_SIZE = 100;
    private static final int MAX_KEYWORD_LENGTH = 50;

    private final ForumPostMapper postMapper;
    private final ForumAttachmentValidator attachmentValidator;
    private final ObjectMapper objectMapper;
    private final ApplicationEventPublisher eventPublisher;

    /** 分页浏览帖子：userId 为空查全部，否则查指定作者的公开帖子（含“我的帖子”）。 */
    public ForumPageResult<ForumPostVO> page(Long userId, long pageNum, long pageSize, String kw)
    {
        return pagePosts(userId, pageNum, pageSize, kw, false);
    }

    public List<ForumPostVO> hotPosts()
    {
        List<ForumPostVO> posts = postMapper.selectHotPosts();
        posts.forEach(this::fillAttachments);
        return posts;
    }

    /** 后台管理分页：全部帖子（含已删可选），作者/关键词可过滤 */
    public ForumPageResult<ForumPostVO> adminPage(long pageNum, long pageSize, String kw, Long userId, boolean includeDeleted)
    {
        return pagePosts(userId, pageNum, pageSize, kw, includeDeleted);
    }

    private ForumPageResult<ForumPostVO> pagePosts(Long userId, long pageNum, long pageSize, String kw, boolean includeDeleted)
    {
        long safePageNum = Math.max(1, pageNum);
        int safePageSize = (int) Math.min(MAX_PAGE_SIZE, Math.max(1, pageSize));
        String keyword = normalizeKeyword(kw);
        long pageIndex = safePageNum - 1;
        if (pageIndex > (Long.MAX_VALUE - safePageSize) / safePageSize)
        {
            long total = postMapper.countPosts(userId, keyword, includeDeleted);
            return new ForumPageResult<>(List.of(), total, safePageNum, safePageSize, false);
        }

        long offset = pageIndex * safePageSize;
        List<ForumPostVO> records = postMapper.selectPostPage(userId, keyword, includeDeleted, safePageSize + 1L, offset);
        // 多取一条判断是否为最后一页。末页的精确总数可由偏移量和结果条数直接计算。
        boolean hasExtraRecord = records.size() > safePageSize;
        long total;
        if (hasExtraRecord || (records.isEmpty() && offset > 0))
        {
            total = postMapper.countPosts(userId, keyword, includeDeleted);
        }
        else
        {
            total = offset + records.size();
        }
        if (hasExtraRecord)
        {
            records = records.subList(0, safePageSize);
        }
        records.forEach(this::fillAttachments);
        return new ForumPageResult<>(records, total, safePageNum, safePageSize, total > offset + safePageSize);
    }

    /** 后台帖子详情：含已删帖与被删作者（帖不存在才报错） */
    public ForumPostVO adminDetail(Long postId)
    {
        requireValidId(postId, "帖子ID不合法");
        ForumPostVO view = postMapper.selectAdminPostDetail(postId);
        if (view == null)
        {
            throw new ServiceException("帖子不存在");
        }
        fillAttachments(view);
        return view;
    }

    /** 帖子详情（游客可看） */
    public ForumPostVO detail(Long postId)
    {
        requireValidId(postId, "帖子ID不合法");
        ForumPostVO view = postMapper.selectPostDetail(postId);
        if (view == null)
        {
            throw new ServiceException("帖子不存在或已删除");
        }
        fillAttachments(view);
        return view;
    }

    /** 发帖：正文与附件至少一项非空 */
    @Transactional(value = "forumTransactionManager", rollbackFor = Exception.class)
    public ForumPostVO create(Long userId, String username, ForumPostCreateRequest request)
    {
        if (userId == null)
        {
            throw new ServiceException("登录状态无效");
        }
        String title = request.getTitle() == null ? "" : request.getTitle().strip();
        if (title.isEmpty())
        {
            throw new ServiceException("帖子标题不能为空");
        }
        String content = ForumContent.normalize(request.getContent(), "帖子正文");
        List<ForumAttachment> attachments = attachmentValidator.validate(request.getAttachments(), true);
        if (content.isEmpty() && attachments.isEmpty())
        {
            throw new ServiceException("正文与图片/视频至少填写一项");
        }

        ForumPost post = new ForumPost();
        post.setUserId(userId);
        post.setTitle(title);
        post.setContent(content);
        post.setAttachments(toJson(attachments));
        post.setCommentCount(0);
        post.setDelFlag("0");
        post.setCreateBy(username);
        if (postMapper.insert(post) != 1)
        {
            throw new ServiceException("发布失败，请稍后重试");
        }
        return detail(post.getPostId());
    }

    /** 编辑自己的帖子：标题/正文/附件全量替换（附件重新走一遍校验） */
    @Transactional(value = "forumTransactionManager", rollbackFor = Exception.class)
    public ForumPostVO update(Long userId, Long postId, ForumPostCreateRequest request)
    {
        if (userId == null)
        {
            throw new ServiceException("登录状态无效");
        }
        requireValidId(postId, "帖子ID不合法");
        ForumPost post = postMapper.selectById(postId);
        if (post == null || !"0".equals(post.getDelFlag()))
        {
            throw new ServiceException("帖子不存在或已删除");
        }
        if (!Objects.equals(post.getUserId(), userId))
        {
            throw new ServiceException("只能编辑自己发布的帖子");
        }
        return applyContent(post, request);
    }

    /** 后台：编辑任意帖子（论坛管理员，不限作者），事务提交后通知帖子作者 */
    @Transactional(value = "forumTransactionManager", rollbackFor = Exception.class)
    public ForumPostVO adminUpdate(Long actorUserId, Long postId, ForumPostCreateRequest request)
    {
        requireValidId(postId, "帖子ID不合法");
        ForumPost post = postMapper.selectById(postId);
        if (post == null || !"0".equals(post.getDelFlag()))
        {
            throw new ServiceException("帖子不存在或已删除");
        }
        // 修改前快照：站内通知的字段级变更明细（applyContent 会原地覆写 post）
        String titleBefore = post.getTitle();
        String contentBefore = post.getContent();
        int attachmentsBefore = parse(post.getAttachments()).size();
        ForumPostVO view = applyContent(post, request);
        eventPublisher.publishEvent(UserModifiedEvent.of(actorUserId, post.getUserId(),
                UserModifiedEvent.DOMAIN_FORUM_POST, postId, "编辑了你的帖子《" + post.getTitle() + "》",
                buildPostChanges(titleBefore, contentBefore, attachmentsBefore, post)));
        return view;
    }

    /** 后台：删除任意帖子（逻辑删除，连带楼层留在库里不再展示），事务提交后通知帖子作者 */
    @Transactional(value = "forumTransactionManager", rollbackFor = Exception.class)
    public void adminDelete(Long actorUserId, Long postId)
    {
        requireValidId(postId, "帖子ID不合法");
        ForumPost post = postMapper.selectById(postId);
        if (post == null || !"0".equals(post.getDelFlag()))
        {
            throw new ServiceException("帖子不存在或已删除");
        }
        postMapper.markDeleted(postId);
        eventPublisher.publishEvent(UserModifiedEvent.of(actorUserId, post.getUserId(),
                UserModifiedEvent.DOMAIN_FORUM_POST, postId, "删除了你的帖子《" + post.getTitle() + "》",
                List.of(new UserModifiedEvent.ChangeItem("帖子状态", "已发布", "已删除"))));
    }

    /** 帖子编辑字段级 diff（标题/正文展示文本由 diff 截断，附件按数量比对） */
    private List<UserModifiedEvent.ChangeItem> buildPostChanges(String titleBefore, String contentBefore,
            int attachmentsBefore, ForumPost after)
    {
        List<UserModifiedEvent.ChangeItem> changes = new ArrayList<>();
        UserModifiedEvent.ChangeItem item;
        if ((item = UserModifiedEvent.diff("标题", titleBefore, after.getTitle())) != null)
        {
            changes.add(item);
        }
        if ((item = UserModifiedEvent.diff("正文", contentBefore, after.getContent())) != null)
        {
            changes.add(item);
        }
        if ((item = UserModifiedEvent.diff("附件数量", attachmentsBefore, parse(after.getAttachments()).size())) != null)
        {
            changes.add(item);
        }
        return changes;
    }

    /** 帖子内容校验与全量替换（作者编辑与后台管理共用） */
    private ForumPostVO applyContent(ForumPost post, ForumPostCreateRequest request)
    {
        String title = request.getTitle() == null ? "" : request.getTitle().strip();
        if (title.isEmpty())
        {
            throw new ServiceException("帖子标题不能为空");
        }
        String content = ForumContent.normalize(request.getContent(), "帖子正文");
        List<ForumAttachment> attachments = attachmentValidator.validate(request.getAttachments(), true);
        if (content.isEmpty() && attachments.isEmpty())
        {
            throw new ServiceException("正文与图片/视频至少填写一项");
        }
        post.setTitle(title);
        post.setContent(content);
        post.setAttachments(toJson(attachments));
        if (postMapper.updateById(post) != 1)
        {
            throw new ServiceException("保存失败，请稍后重试");
        }
        return detail(post.getPostId());
    }

    /** 删帖：仅帖子作者本人 */
    @Transactional(value = "forumTransactionManager", rollbackFor = Exception.class)
    public void delete(Long userId, Long postId)
    {
        if (userId == null)
        {
            throw new ServiceException("登录状态无效");
        }
        requireValidId(postId, "帖子ID不合法");
        ForumPost post = postMapper.selectById(postId);
        if (post == null || !"0".equals(post.getDelFlag()))
        {
            throw new ServiceException("帖子不存在或已删除");
        }
        if (!Objects.equals(post.getUserId(), userId))
        {
            throw new ServiceException("只能删除自己发布的帖子");
        }
        postMapper.markDeleted(postId);
    }

    /** 点赞或取消，重复操作保持原状。返回操作后的点赞数。 */
    @Transactional(value = "forumTransactionManager", rollbackFor = Exception.class)
    public ForumLikeVO setLiked(Long userId, Long postId, boolean liked)
    {
        if (userId == null)
        {
            throw new ServiceException("登录状态无效");
        }
        requireValidId(postId, "帖子ID不合法");
        int changed = liked ? postMapper.insertLike(postId, userId) : postMapper.deleteLike(postId, userId);
        if (changed == 1 && postMapper.changeLikeCount(postId, liked ? 1 : -1) != 1)
        {
            throw new ServiceException("帖子不存在或已删除");
        }
        Integer likeCount = postMapper.selectLikeCount(postId);
        if (likeCount == null)
        {
            throw new ServiceException("帖子不存在或已删除");
        }
        return new ForumLikeVO(postId, liked, likeCount);
    }

    /** 所给帖子中本人点过赞的 ID */
    public List<Long> likedPostIds(Long userId, List<Long> postIds)
    {
        List<Long> ids = postIds.stream().filter(id -> id != null && id > 0).distinct().toList();
        if (ids.size() > MAX_PAGE_SIZE)
        {
            throw new ServiceException("一次最多查询" + MAX_PAGE_SIZE + "个帖子");
        }
        return ids.isEmpty() ? List.of() : postMapper.selectLikedPostIds(userId, ids);
    }

    private void fillAttachments(ForumPostVO view)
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
            // 单条脏数据不阻断整个列表，记录后按无附件处理
            log.warn("论坛帖子附件解析失败：{}", exception.getMessage());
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

    private String normalizeKeyword(String kw)
    {
        if (kw == null)
        {
            return null;
        }
        String keyword = kw.strip();
        if (keyword.isEmpty())
        {
            return null;
        }
        return keyword.length() > MAX_KEYWORD_LENGTH ? keyword.substring(0, MAX_KEYWORD_LENGTH) : keyword;
    }

    private void requireValidId(Long id, String message)
    {
        if (id == null || id <= 0)
        {
            throw new ServiceException(message);
        }
    }
}
