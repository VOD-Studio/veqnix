package com.lxq.cloud.module.im.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 用户在线状态事件。
 *
 * @author lxq
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ImPresenceVO
{
    private Long userId;

    private boolean online;

    private boolean away;
}
