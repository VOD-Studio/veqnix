package com.lxq.cloud.module.forum.service;

import com.lxq.cloud.module.forum.mapper.ForumPostMapper;
import com.lxq.cloud.module.forum.vo.ForumLikeVO;
import com.lxq.cloud.module.forum.vo.ForumPageResult;
import com.lxq.cloud.module.forum.vo.ForumPostVO;
import com.lxq.common.core.exception.ServiceException;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.LongStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class ForumPostServiceTest
{
    private final ForumPostMapper postMapper = mock(ForumPostMapper.class);
    private final ForumPostService service = new ForumPostService(postMapper, null, null, null);

    @Test
    void publicFirstPageReturnsExactTotalWithoutCounting()
    {
        List<ForumPostVO> posts = List.of(new ForumPostVO(), new ForumPostVO(), new ForumPostVO());
        when(postMapper.selectPostPage(null, null, false, 11, 0)).thenReturn(posts);

        ForumPageResult<ForumPostVO> page = service.page(null, 1, 10, null);

        assertEquals(posts, page.getRecords());
        assertEquals(3, page.getTotal());
        assertFalse(page.isHasMore());
        verify(postMapper).selectPostPage(null, null, false, 11, 0);
        verifyNoMoreInteractions(postMapper);
    }

    @Test
    void fullLastPageUsesPageOffsetAndCountOfRecords()
    {
        List<ForumPostVO> posts = List.of(new ForumPostVO(), new ForumPostVO());
        when(postMapper.selectPostPage(9L, "匹配词", true, 3, 2)).thenReturn(posts);

        ForumPageResult<ForumPostVO> page = service.adminPage(2, 2, " 匹配词 ", 9L, true);

        assertEquals(posts, page.getRecords());
        assertEquals(4, page.getTotal());
        assertFalse(page.isHasMore());
        verify(postMapper).selectPostPage(9L, "匹配词", true, 3, 2);
        verifyNoMoreInteractions(postMapper);
    }

    @Test
    void nonterminalPageTrimsLookaheadAndCountsMatchingRows()
    {
        ForumPostVO visiblePost = new ForumPostVO();
        ForumPostVO lookahead = new ForumPostVO();
        when(postMapper.selectPostPage(null, "标题", false, 2, 0)).thenReturn(List.of(visiblePost, lookahead));
        when(postMapper.countPosts(null, "标题", false)).thenReturn(9L);

        ForumPageResult<ForumPostVO> page = service.page(null, 0, 0, "标题");

        assertEquals(List.of(visiblePost), page.getRecords());
        assertEquals(9, page.getTotal());
        assertEquals(1, page.getPageNum());
        assertEquals(1, page.getPageSize());
        assertTrue(page.isHasMore());
    }

    @Test
    void outOfRangePageReturnsActualTotal()
    {
        when(postMapper.selectPostPage(9L, null, false, 11, 10)).thenReturn(List.of());
        when(postMapper.countPosts(9L, null, false)).thenReturn(3L);

        ForumPageResult<ForumPostVO> page = service.page(9L, 2, 10, "");

        assertTrue(page.getRecords().isEmpty());
        assertEquals(3, page.getTotal());
        assertFalse(page.isHasMore());
    }

    @Test
    void hasMoreFollowsExactCountWhenRowsAreDeletedBetweenQueries()
    {
        when(postMapper.selectPostPage(null, null, false, 2, 0))
                .thenReturn(List.of(new ForumPostVO(), new ForumPostVO()));
        when(postMapper.countPosts(null, null, false)).thenReturn(1L);

        ForumPageResult<ForumPostVO> page = service.page(null, 1, 1, null);

        assertEquals(1, page.getRecords().size());
        assertEquals(1, page.getTotal());
        assertFalse(page.isHasMore());
    }

    @Test
    void enormousPageAvoidsOverflowingOffset()
    {
        when(postMapper.countPosts(null, null, false)).thenReturn(3L);

        ForumPageResult<ForumPostVO> page = service.page(null, Long.MAX_VALUE, Long.MAX_VALUE, null);

        assertTrue(page.getRecords().isEmpty());
        assertEquals(3, page.getTotal());
        assertEquals(Long.MAX_VALUE, page.getPageNum());
        assertEquals(100, page.getPageSize());
        assertFalse(page.isHasMore());
        verify(postMapper).countPosts(null, null, false);
        verifyNoMoreInteractions(postMapper);
    }

    @Test
    void repeatedLikesDoNotChangeTheCount()
    {
        when(postMapper.insertLike(3L, 9L)).thenReturn(1, 0);
        when(postMapper.changeLikeCount(3L, 1)).thenReturn(1);
        when(postMapper.selectLikeCount(3L)).thenReturn(5);

        assertEquals(new ForumLikeVO(3L, true, 5), service.setLiked(9L, 3L, true));
        assertEquals(new ForumLikeVO(3L, true, 5), service.setLiked(9L, 3L, true));
        verify(postMapper, times(1)).changeLikeCount(3L, 1);

        // 没点过赞时取消，不能把计数减掉
        service.setLiked(9L, 3L, false);
        verify(postMapper, never()).changeLikeCount(3L, -1);
    }

    @Test
    void likingAMissingPostFailsSoTheRecordIsRolledBack()
    {
        when(postMapper.insertLike(4L, 9L)).thenReturn(1);
        assertThrows(ServiceException.class, () -> service.setLiked(9L, 4L, true));
    }

    @Test
    void likedLookupIsDeduplicatedAndBounded()
    {
        when(postMapper.selectLikedPostIds(9L, List.of(2L, 1L))).thenReturn(List.of(1L));
        assertEquals(List.of(1L), service.likedPostIds(9L, List.of(2L, 1L, 2L, -1L)));
        assertEquals(List.of(), service.likedPostIds(9L, List.of()));
        assertThrows(ServiceException.class,
                () -> service.likedPostIds(9L, LongStream.rangeClosed(1, 101).boxed().toList()));
    }
}
