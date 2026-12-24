package com.lxq.cloud.module.music.vo;

import lombok.Data;

import java.util.List;

/**
 * 音乐来源描述（前端据 capabilities 显隐入口；后台状态卡同时带 health）。
 *
 * @author lxq
 */
@Data
public class MusicProviderVO
{
    private String code;

    private String name;

    private boolean defaultProvider;

    private List<String> capabilities;

    /** SERVING / DEGRADED / UNREACHABLE；门户接口不填 */
    private String health;
}
