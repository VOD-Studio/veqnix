package com.lxq.cloud.module.im.collab.vo;

import lombok.Data;

/**
 * 投票人名单项（按选项聚合前的扁平行，服务端按 optionId 分组）。
 *
 * @author lxq
 */
@Data
public class ImVoterVO
{
    private Long optionId;

    private Long userId;

    private String avatar;

    private boolean federated;

    /** 展示名（优先群昵称，回退平台昵称/账号） */
    private String displayName;
}
