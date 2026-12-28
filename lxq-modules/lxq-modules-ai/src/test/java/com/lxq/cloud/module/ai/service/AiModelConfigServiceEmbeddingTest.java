package com.lxq.cloud.module.ai.service;

import com.lxq.cloud.module.ai.entity.AiModelConfig;
import com.lxq.cloud.module.ai.knowledge.service.EmbeddingClient;
import com.lxq.cloud.module.ai.mapper.AiModelConfigMapper;
import com.lxq.common.core.exception.ServiceException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 模型配置里的「向量模型」类型：校验、归一化、测试连接 */
class AiModelConfigServiceEmbeddingTest
{
    private AiModelConfigMapper mapper;

    private EmbeddingClient embeddingClient;

    private AiModelConfigService service;

    private static AiModelConfig embedding()
    {
        AiModelConfig row = new AiModelConfig();
        row.setModelName("百炼向量");
        row.setProvider("dashscope");
        row.setBaseUrl("https://dashscope.aliyuncs.com/compatible-mode/v1");
        row.setApiKey("sk-abcdefghijk");
        row.setModelCode("text-embedding-v4");
        row.setModelType("embedding");
        row.setDimensions(512);
        // 前端表单可能带着对话参数的默认值，向量模型不应存下它们
        row.setTemperature(1.0);
        row.setMaxTokens(8192);
        row.setTopP(0.95);
        return row;
    }

    @BeforeEach
    void setUp()
    {
        mapper = mock(AiModelConfigMapper.class);
        embeddingClient = mock(EmbeddingClient.class);
        service = new AiModelConfigService(mapper, mock(AiModelManager.class), embeddingClient);
    }

    @Test
    void addEmbeddingModelClearsChatParamsAndKeepsDimensions()
    {
        AiModelConfig row = embedding();
        service.add(row);
        ArgumentCaptor<AiModelConfig> saved = ArgumentCaptor.forClass(AiModelConfig.class);
        verify(mapper).insert(saved.capture());
        assertEquals("embedding", saved.getValue().getModelType());
        assertEquals(512, saved.getValue().getDimensions());
        assertNull(saved.getValue().getTemperature());
        assertNull(saved.getValue().getMaxTokens());
        assertNull(saved.getValue().getTopP());
        assertEquals("https://dashscope.aliyuncs.com/compatible-mode", saved.getValue().getBaseUrl(), "端点前缀应归一化（去掉 /v1）");
        assertEquals("1", saved.getValue().getStatus(), "新增默认停用，需手动启用");
    }

    @Test
    void missingDimensionsDefaultsTo512()
    {
        AiModelConfig row = embedding();
        row.setDimensions(null);
        service.add(row);
        ArgumentCaptor<AiModelConfig> saved = ArgumentCaptor.forClass(AiModelConfig.class);
        verify(mapper).insert(saved.capture());
        assertEquals(512, saved.getValue().getDimensions());
    }

    @Test
    void outOfRangeDimensionsAreRejected()
    {
        AiModelConfig tooSmall = embedding();
        tooSmall.setDimensions(8);
        assertThrows(ServiceException.class, () -> service.add(tooSmall));
        AiModelConfig tooBig = embedding();
        tooBig.setDimensions(100000);
        assertThrows(ServiceException.class, () -> service.add(tooBig));
    }

    @Test
    void chatModelNeverKeepsDimensions()
    {
        AiModelConfig chat = embedding();
        chat.setModelType("chat");
        chat.setModelCode("qwen-plus");
        service.add(chat);
        ArgumentCaptor<AiModelConfig> saved = ArgumentCaptor.forClass(AiModelConfig.class);
        verify(mapper).insert(saved.capture());
        assertNull(saved.getValue().getDimensions());
        assertEquals(1.0, saved.getValue().getTemperature());
    }

    @Test
    void unknownModelTypeIsRejected()
    {
        AiModelConfig row = embedding();
        row.setModelType("rerank");
        ServiceException e = assertThrows(ServiceException.class, () -> service.add(row));
        assertTrue(e.getMessage().contains("embedding"), e.getMessage());
    }

    @Test
    void testingAnEmbeddingModelCallsPingNotChatCompletion()
    {
        when(embeddingClient.ping(anyString(), anyString(), anyString(), anyInt(), anyBoolean())).thenReturn(512);
        Map<String, Object> result = service.test(embedding());
        assertEquals("返回 512 维向量", result.get("reply"));
        verify(embeddingClient).ping("https://dashscope.aliyuncs.com/compatible-mode", "sk-abcdefghijk", "text-embedding-v4", 512, false);
    }

    @Test
    void embeddingTestFailureIsShownToTheAdmin()
    {
        when(embeddingClient.ping(anyString(), anyString(), anyString(), anyInt(), anyBoolean()))
                .thenThrow(new EmbeddingClient.EmbeddingException("向量模型返回 HTTP 404：not found"));
        ServiceException e = assertThrows(ServiceException.class, () -> service.test(embedding()));
        assertTrue(e.getMessage().contains("连接失败") && e.getMessage().contains("/v1/embeddings"), e.getMessage());
    }

    @Test
    void maskedKeyInTestFallsBackToStoredKey()
    {
        AiModelConfig stored = embedding();
        stored.setId(9L);
        when(mapper.selectById(9L)).thenReturn(stored);
        when(embeddingClient.ping(anyString(), anyString(), anyString(), anyInt(), anyBoolean())).thenReturn(512);
        AiModelConfig input = embedding();
        input.setId(9L);
        input.setApiKey("sk-****hijk");
        service.test(input);
        verify(embeddingClient).ping(anyString(), org.mockito.ArgumentMatchers.eq("sk-abcdefghijk"), anyString(), anyInt(), anyBoolean());
    }
}
