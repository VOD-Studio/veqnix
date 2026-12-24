package com.lxq.cloud.module.ai.tool;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.ai.service.AiMcpToolService;
import com.lxq.cloud.module.music.config.MusicProperties;
import com.lxq.cloud.module.music.provider.MusicProviderRegistry;
import com.lxq.cloud.module.music.provider.netease.NeteaseProvider;
import org.junit.jupiter.api.Test;
import org.springframework.ai.tool.ToolCallback;

import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class MusicReadToolsTest
{
    @Test
    void allFourToolsMountWhenServiceEnabledAndNothingDisabled()
    {
        ToolCallback[] callbacks = tools(true, Set.of()).enabledCallbacks();
        assertEquals(Set.of("searchMusic", "getMusicPlaylist", "getSongLyrics", "getMyMusic"), names(callbacks));
        for (ToolCallback callback : callbacks)
        {
            assertFalse(callback.getToolDefinition().inputSchema().contains("toolContext"),
                    "ToolContext 由编排方注入，不能暴露给模型");
        }
    }

    @Test
    void disabledInMcpRegistryAreSkipped()
    {
        ToolCallback[] callbacks = tools(true, Set.of("getMyMusic", "getSongLyrics")).enabledCallbacks();
        assertEquals(Set.of("searchMusic", "getMusicPlaylist"), names(callbacks));
    }

    @Test
    void nothingMountsWhenNoProviderEnabled()
    {
        assertEquals(0, tools(false, Set.of()).enabledCallbacks().length);
    }

    private static MusicReadTools tools(boolean enabled, Set<String> disabled)
    {
        MusicProperties properties = new MusicProperties();
        MusicProperties.Provider netease = new MusicProperties.Provider();
        netease.setEnabled(enabled);
        properties.getProviders().put("netease", netease);
        MusicProviderRegistry providers = new MusicProviderRegistry(
                List.of(new NeteaseProvider(properties, new ObjectMapper())), properties);
        AiMcpToolService mcp = new AiMcpToolService(null)
        {
            @Override
            public Set<String> disabledAmong(Collection<String> toolNames)
            {
                return disabled;
            }
        };
        return new MusicReadTools(null, null, providers, mcp);
    }

    private static Set<String> names(ToolCallback[] callbacks)
    {
        return Arrays.stream(callbacks).map(c -> c.getToolDefinition().name()).collect(Collectors.toSet());
    }
}
