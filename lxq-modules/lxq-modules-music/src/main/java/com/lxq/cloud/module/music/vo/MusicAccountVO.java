package com.lxq.cloud.module.music.vo;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 当前用户在某音乐平台的绑定状态（凭据不下发前端）。
 *
 * @author lxq
 */
@Data
public class MusicAccountVO
{
    /** 云音乐是否有可用来源（false 时前端隐藏绑定入口） */
    private boolean serviceEnabled;

    /** 服务端是否配置了凭据加密密钥（false 时只能匿名使用，绑定按钮置灰） */
    private boolean bindable;

    private String provider;

    private String providerName;

    private boolean bound;

    /** 0 正常 2 已失效（需重新扫码） */
    private String status;

    private String providerUserId;

    private String nickname;

    private String avatarUrl;

    private LocalDateTime bindTime;

    private LocalDateTime lastRefreshTime;
}
