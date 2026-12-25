package com.lxq.cloud.module.im.vo;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * 跨会话搜索的一页结果，最新的在前。
 *
 * @param nextCursor 取下一页时作为 before 传回；没有更多结果时为空
 */
public record ImSearchPageVO(List<ImSearchHitVO> records, boolean hasMore,
                             @JsonInclude(JsonInclude.Include.NON_NULL) String nextCursor)
{
}
