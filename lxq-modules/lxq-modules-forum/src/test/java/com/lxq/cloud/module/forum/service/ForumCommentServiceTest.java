package com.lxq.cloud.module.forum.service;

import com.lxq.cloud.module.forum.entity.ForumComment;
import com.lxq.cloud.module.forum.entity.ForumPost;
import com.lxq.cloud.module.forum.mapper.ForumCommentMapper;
import com.lxq.cloud.module.forum.mapper.ForumPostMapper;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class ForumCommentServiceTest
{
    @Test
    void deletingFloorSubtractsAllAffectedRepliesInOneUpdate()
    {
        ForumCommentMapper commentMapper = mock(ForumCommentMapper.class);
        ForumPostMapper postMapper = mock(ForumPostMapper.class);
        ForumCommentService service = new ForumCommentService(commentMapper, postMapper, null, null,
                mock(ApplicationEventPublisher.class));
        ForumComment floor = new ForumComment();
        floor.setPostId(10L);
        floor.setUserId(2L);
        floor.setCommentId(15L);
        floor.setDelFlag("0");
        when(commentMapper.selectById(15L)).thenReturn(floor);
        when(postMapper.selectById(10L)).thenReturn(new ForumPost());
        when(commentMapper.markDeleted(15L)).thenReturn(1);
        when(commentMapper.markDeletedByRoot(15L)).thenReturn(100);

        service.delete(2L, 10L, 15L);

        verify(postMapper).selectById(10L);
        verify(postMapper).changeCommentCount(10L, -101);
        verifyNoMoreInteractions(postMapper);
    }
}
