package com.lxq.cloud.module.music.provider;

import com.lxq.cloud.module.music.config.MusicProperties;
import com.lxq.common.core.exception.ServiceException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 音乐来源注册表：收集全部 {@link MusicProvider} Bean，按 music.providers.{code}.enabled 过滤。
 *
 * <p>新增平台 = 新写一个 MusicProvider 实现 + 配置里打开开关；上层服务、接口、播放器、AI 工具零改动。</p>
 *
 * @author lxq
 */
@Component
public class MusicProviderRegistry
{
    private static final Logger log = LoggerFactory.getLogger(MusicProviderRegistry.class);

    private final Map<String, MusicProvider> providers = new LinkedHashMap<>();

    private final String defaultCode;

    public MusicProviderRegistry(List<MusicProvider> all, MusicProperties properties)
    {
        for (MusicProvider provider : all)
        {
            if (properties.isProviderEnabled(provider.code()))
            {
                providers.put(provider.code(), provider);
            }
        }
        String configured = properties.getDefaultProvider();
        this.defaultCode = providers.containsKey(configured) ? configured
                : providers.keySet().stream().findFirst().orElse(configured);
        log.info("[Music] 已启用音乐来源 {}，默认 {}", providers.keySet(), defaultCode);
    }

    /** 是否至少有一个可用来源（无则门户播放器与音乐页整体隐藏） */
    public boolean anyEnabled()
    {
        return !providers.isEmpty();
    }

    public String defaultCode()
    {
        return defaultCode;
    }

    public List<MusicProvider> all()
    {
        return List.copyOf(providers.values());
    }

    public boolean isEnabled(String code)
    {
        return providers.containsKey(code);
    }

    /** code 为空取默认来源；未启用抛业务异常 */
    public MusicProvider require(String code)
    {
        String key = code == null || code.isBlank() ? defaultCode : code.strip();
        MusicProvider provider = providers.get(key);
        if (provider == null)
        {
            throw new ServiceException("音乐平台未开启：" + key);
        }
        return provider;
    }

    /** 按 ID 前缀定位来源 */
    public MusicProvider of(MusicId id)
    {
        return require(id.provider());
    }

    /** 要求来源具备某能力 */
    public MusicProvider require(String code, MusicCapability capability)
    {
        MusicProvider provider = require(code);
        if (!provider.supports(capability))
        {
            throw new ServiceException(provider.displayName() + " 暂不支持此功能");
        }
        return provider;
    }
}
