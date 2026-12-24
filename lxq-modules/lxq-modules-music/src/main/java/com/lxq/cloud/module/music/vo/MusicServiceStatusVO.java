package com.lxq.cloud.module.music.vo;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 后台服务状态卡片。
 *
 * @author lxq
 */
@Data
public class MusicServiceStatusVO
{
    private boolean enabled;

    /** 凭据加密密钥是否已配置（未配置时无法绑定平台账号） */
    private boolean credentialKeyConfigured;

    private String quality;

    private List<MusicProviderVO> providers = new ArrayList<>();

    private long boundAccounts;

    private long expiredAccounts;

    private long enabledPlaylists;
}
