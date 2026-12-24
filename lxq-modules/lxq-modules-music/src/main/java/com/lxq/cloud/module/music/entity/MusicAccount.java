package com.lxq.cloud.module.music.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 平台用户 ↔ 音乐平台账号绑定（每个平台一行；凭据 AES-GCM 加密后存 credential_enc，明文绝不落库）。
 *
 * <p>同一平台内一人一号、一号一人：多人共享同一平台账号时任一方解绑（上游登出）会让其他人一起失效。</p>
 *
 * @author lxq
 */
@Data
@TableName("music_account")
public class MusicAccount implements Serializable
{
    private static final long serialVersionUID = 1L;

    public static final String STATUS_ACTIVE = "0";
    public static final String STATUS_EXPIRED = "2";

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    /** 平台编码（netease / qq / kugou …） */
    private String provider;

    /** 平台侧用户 ID */
    private String providerUserId;

    private String nickname;

    private String avatarUrl;

    /** 加密后的平台凭据（v1:base64） */
    private String credentialEnc;

    private String status;

    private LocalDateTime bindTime;

    private LocalDateTime lastRefreshTime;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
