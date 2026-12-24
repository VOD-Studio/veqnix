package com.lxq.cloud.module.music.vo;

import lombok.AllArgsConstructor;
import lombok.Data;

import java.util.List;

/**
 * 分页结果（与 GamePageResult / ForumPageResult 同款）。
 *
 * @author lxq
 */
@Data
@AllArgsConstructor
public class MusicPageResult<T>
{
    private List<T> records;

    private long total;

    private long pageNum;

    private long pageSize;

    private boolean hasMore;
}
