package com.lxq.cloud.module.forum.vo;

import lombok.AllArgsConstructor;
import lombok.Data;

import java.util.List;

/**
 * 门户分页结果（与 IM ImPageResult 同款）。
 *
 * @author lxq
 */
@Data
@AllArgsConstructor
public class ForumPageResult<T>
{
    private List<T> records;

    private long total;

    private long pageNum;

    private long pageSize;

    private boolean hasMore;
}
