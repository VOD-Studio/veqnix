package com.lxq.cloud.module.im.vo;

import lombok.AllArgsConstructor;
import lombok.Data;

import java.util.List;

/**
 * 门户分页结果。
 *
 * @author lxq
 */
@Data
@AllArgsConstructor
public class ImPageResult<T>
{
    private List<T> records;

    private long total;

    private long pageNum;

    private long pageSize;

    private boolean hasMore;
}
