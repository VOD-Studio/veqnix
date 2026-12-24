package com.lxq.cloud.module.forum.service;

import com.lxq.cloud.module.forum.dto.ForumCommentCreateRequest;
import com.lxq.cloud.module.forum.dto.ForumPostCreateRequest;
import com.lxq.cloud.module.forum.entity.ForumComment;
import com.lxq.cloud.module.forum.entity.ForumPost;
import com.lxq.cloud.module.forum.mapper.ForumCommentMapper;
import com.lxq.cloud.module.forum.mapper.ForumPostMapper;
import com.lxq.cloud.module.forum.vo.ForumCommentVO;
import com.lxq.cloud.module.forum.vo.ForumPostVO;
import com.lxq.common.core.exception.ServiceException;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ForumLongContentTest
{
    private static final long USER_ID = 7L;
    private static final long POST_ID = 10L;
    private static final long COMMENT_ID = 15L;
    private static final String MAX_CONTENT = "汉".repeat(29_999) + "😀".repeat(170_001);

    private final ForumPostMapper postMapper = mock(ForumPostMapper.class);
    private final ForumCommentMapper commentMapper = mock(ForumCommentMapper.class);
    private final ForumAttachmentValidator attachments = mock(ForumAttachmentValidator.class);
    private final ForumPostService posts = new ForumPostService(postMapper, attachments, null,
            mock(ApplicationEventPublisher.class));
    private final ForumCommentService comments = new ForumCommentService(commentMapper, postMapper, attachments, null,
            mock(ApplicationEventPublisher.class));

    @Test
    void publishesAndEditsTwoHundredThousandLettersAndEmojiWithoutTruncation()
    {
        ForumPostVO stored = new ForumPostVO();
        ForumPost existing = existingPost();
        when(attachments.validate(null, true)).thenReturn(List.of());
        when(postMapper.selectById(POST_ID)).thenReturn(existing);
        when(postMapper.selectPostDetail(POST_ID)).thenReturn(stored);
        when(postMapper.insert(any(ForumPost.class))).thenAnswer(call -> {
            ForumPost post = call.getArgument(0);
            post.setPostId(POST_ID);
            stored.setContent(post.getContent());
            return 1;
        });
        when(postMapper.updateById(existing)).thenAnswer(call -> {
            stored.setContent(existing.getContent());
            return 1;
        });

        assertEquals(MAX_CONTENT, posts.create(USER_ID, "tester", post(MAX_CONTENT)).getContent());
        String edited = "编" + MAX_CONTENT.substring(1);
        assertEquals(edited, posts.update(USER_ID, POST_ID, post(edited)).getContent());
        assertEquals(MAX_CONTENT, posts.adminUpdate(USER_ID, POST_ID, post(MAX_CONTENT)).getContent());
    }

    @Test
    void publishesALongReplyAndRejectsOneCharacterOverTheLimit()
    {
        ForumComment root = new ForumComment();
        root.setPostId(POST_ID);
        root.setCommentId(1L);
        root.setUserId(USER_ID);
        root.setDelFlag("0");
        ForumCommentVO stored = new ForumCommentVO();
        when(postMapper.existsActivePost(POST_ID)).thenReturn(true);
        when(postMapper.changeCommentCount(POST_ID, 1)).thenReturn(1);
        when(attachments.validate(null, false)).thenReturn(List.of());
        when(commentMapper.selectById(1L)).thenReturn(root);
        when(commentMapper.selectCommentById(COMMENT_ID)).thenReturn(stored);
        when(commentMapper.insert(any(ForumComment.class))).thenAnswer(call -> {
            ForumComment comment = call.getArgument(0);
            comment.setCommentId(COMMENT_ID);
            stored.setContent(comment.getContent());
            stored.setRootCommentId(comment.getRootCommentId());
            return 1;
        });
        ForumCommentCreateRequest request = new ForumCommentCreateRequest();
        request.setReplyToCommentId(1L);
        request.setContent(MAX_CONTENT);
        ForumCommentVO saved = comments.create(USER_ID, "tester", POST_ID, request);
        assertEquals(1L, saved.getRootCommentId());
        assertEquals(MAX_CONTENT, saved.getContent());

        request.setContent(MAX_CONTENT + "超");
        ServiceException error = assertThrows(ServiceException.class,
                () -> comments.create(USER_ID, "tester", POST_ID, request));
        assertEquals("评论内容不能超过200000个字符", error.getMessage());
    }

    @Test
    void rejectsOverlongPostsOnCreateOwnerEditAndAdminEdit()
    {
        when(postMapper.selectById(POST_ID)).thenReturn(existingPost());
        ForumPostCreateRequest request = post(MAX_CONTENT + "超");

        assertEquals("帖子正文不能超过200000个字符", assertThrows(ServiceException.class,
                () -> posts.create(USER_ID, "tester", request)).getMessage());
        assertThrows(ServiceException.class, () -> posts.update(USER_ID, POST_ID, request));
        assertThrows(ServiceException.class, () -> posts.adminUpdate(USER_ID, POST_ID, request));
    }

    private static ForumPostCreateRequest post(String content)
    {
        ForumPostCreateRequest request = new ForumPostCreateRequest();
        request.setTitle("长文");
        request.setContent(content);
        return request;
    }

    private static ForumPost existingPost()
    {
        ForumPost post = new ForumPost();
        post.setPostId(POST_ID);
        post.setUserId(USER_ID);
        post.setDelFlag("0");
        return post;
    }
}
