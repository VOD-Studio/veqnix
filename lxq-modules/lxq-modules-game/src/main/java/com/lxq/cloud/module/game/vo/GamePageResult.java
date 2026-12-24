package com.lxq.cloud.module.game.vo;

import lombok.AllArgsConstructor;
import lombok.Data;

import java.util.List;

/**
 * 游戏模块分页结果（与 forum 的 ForumPageResult / im 的 ImPageResult 同款）。
 *
 * @author lxq
 */
@Data
@AllArgsConstructor
public class GamePageResult<T>
{
    private List<T> records;

    private long total;

    private long pageNum;

    private long pageSize;

    private boolean hasMore;
}
