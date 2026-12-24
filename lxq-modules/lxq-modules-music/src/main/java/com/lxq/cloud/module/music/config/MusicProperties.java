package com.lxq.cloud.module.music.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 云音乐模块配置（application.yml 的 music.*）。
 *
 * <p>平台凭据（网易云 cookie 等）以 credential-key 做 AES-GCM 加密后入库，密钥只在服务端环境变量里，
 * 永不下发前端；未配置密钥时禁止绑定平台账号（匿名浏览与播放不受影响）。</p>
 *
 * @author lxq
 */
@Data
@Component
@ConfigurationProperties(prefix = "music")
public class MusicProperties
{
    /** 默认音乐来源（ID 不带前缀时即网易云，见 MusicId） */
    private String defaultProvider = "netease";

    /** 各来源开关与连接参数，key 为平台编码 */
    private Map<String, Provider> providers = new LinkedHashMap<>();

    /** 平台凭据加密密钥（任意长度口令，SHA-256 派生 AES-256 密钥）；留空则不允许绑定账号 */
    private String credentialKey = "";

    private Stream stream = new Stream();

    /** 播放音质上限：standard / exhigh / lossless / hires */
    private String quality = "exhigh";

    public boolean isProviderEnabled(String code)
    {
        Provider provider = providers.get(code);
        return provider != null && provider.isEnabled();
    }

    public Provider provider(String code)
    {
        return providers.getOrDefault(code, new Provider());
    }

    @Data
    public static class Provider
    {
        private boolean enabled = false;

        /** 单次上游请求超时（秒） */
        private int timeoutSeconds = 10;

        /** 可选 HTTP 代理（如 http://127.0.0.1:7890），境外部署访问国内平台时用 */
        private String proxy = "";
    }

    @Data
    public static class Stream
    {
        /** 播放链接 HMAC 密钥；留空则每次启动随机生成（重启后旧链接失效，播放器会自动重取） */
        private String signingKey = "";

        /** 匿名（站点歌单）链接有效期 */
        private int ttlHours = 6;

        /**
         * 登录用户链接有效期：链接携带该用户的平台权益（会员曲目），退出登录后不应长期可用；
         * 播放器遇到过期链接会经数据源自动重取，用户无感
         */
        private int userTtlMinutes = 60;
    }
}
