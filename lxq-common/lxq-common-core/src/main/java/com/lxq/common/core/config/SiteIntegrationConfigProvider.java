package com.lxq.common.core.config;

import java.util.Map;
import java.util.Optional;

/**
 * 跨模块读取「站点与集成配置」的只读接口。
 * 优先级：数据库后台已保存的非空值 > 环境变量 / application.yml 兜底值。
 */
public interface SiteIntegrationConfigProvider
{
    /** 获取后台已保存的非空配置值（敏感项自动解密）；未配置时返回 empty。 */
    Optional<String> get(String key);

    /** 优先返回后台非空配置，否则返回调用方给出的兜底值。 */
    default String getOrDefault(String key, String fallback)
    {
        return get(key).filter(v -> !v.isBlank()).orElse(fallback == null ? "" : fallback);
    }

    /** 读取布尔配置。 */
    default boolean getBoolean(String key, boolean fallback)
    {
        Optional<String> raw = get(key).filter(v -> !v.isBlank());
        if (raw.isEmpty())
        {
            return fallback;
        }
        String v = raw.get().trim().toLowerCase();
        if ("true".equals(v) || "1".equals(v) || "yes".equals(v))
        {
            return true;
        }
        if ("false".equals(v) || "0".equals(v) || "no".equals(v))
        {
            return false;
        }
        return fallback;
    }

    /** 读取整数配置。 */
    default int getInt(String key, int fallback)
    {
        Optional<String> raw = get(key).filter(v -> !v.isBlank());
        if (raw.isEmpty())
        {
            return fallback;
        }
        try
        {
            return Integer.parseInt(raw.get().trim());
        }
        catch (NumberFormatException ex)
        {
            return fallback;
        }
    }

    /**
     * 更新功能总开关分组（仅允许写入 {@link SiteIntegrationKeys#GROUP_FEATURES} 下的布尔键，不触碰密钥等敏感配置）。
     */
    default void saveFeatureToggles(Map<String, String> values, String operator)
    {
        throw new UnsupportedOperationException("当前运行环境不支持写入功能总开关");
    }
}
