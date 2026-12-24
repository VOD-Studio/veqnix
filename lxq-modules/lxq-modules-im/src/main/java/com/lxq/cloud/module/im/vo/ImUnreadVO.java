package com.lxq.cloud.module.im.vo;

import lombok.AllArgsConstructor;
import lombok.Data;

import java.util.Map;

/**
 * 当前用户未读汇总。
 *
 * <p>群聊未读独立放在 groups（群ID→未读数）：群 id 与单聊会话 id 是两套自增序列，
 * 合并到同一个 map 会键碰撞。</p>
 *
 * @author lxq
 */
@Data
@AllArgsConstructor
public class ImUnreadVO
{
    /** 单聊 + 群聊未读总和 */
    private int total;

    /** 单聊会话未读（会话ID→未读数） */
    private Map<Long, Integer> conversations;

    /** 群聊未读（群ID→未读数） */
    private Map<Long, Integer> groups;
}
