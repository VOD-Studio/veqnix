package com.lxq.cloud.module.music.vo;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 后台绑定账号列表行（JOIN sys_user 取平台账号与昵称；不含凭据）。
 *
 * @author lxq
 */
@Data
public class MusicAccountAdminVO
{
    private Long id;

    private Long userId;

    private String userName;

    private String userNickName;

    private String provider;

    private String providerUserId;

    private String nickname;

    private String avatarUrl;

    private String status;

    private LocalDateTime bindTime;

    private LocalDateTime lastRefreshTime;
}
