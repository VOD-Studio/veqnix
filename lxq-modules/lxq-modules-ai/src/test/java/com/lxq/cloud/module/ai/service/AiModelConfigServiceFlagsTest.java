package com.lxq.cloud.module.ai.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.lxq.cloud.module.ai.entity.AiModelConfig;
import com.lxq.cloud.module.ai.knowledge.service.EmbeddingClient;
import com.lxq.cloud.module.ai.mapper.AiModelConfigMapper;
import com.lxq.common.core.exception.ServiceException;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.OpenAiChatModel;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 模型配置里的两个按行开关：「出站代理」（chat/vision/embedding）与「推理模型」（chat/vision） */
class AiModelConfigServiceFlagsTest
{
    private AiModelConfigMapper mapper;

    private AiModelManager modelManager;

    private AiModelConfigService service;

    @BeforeAll
    static void initMybatisLambdaCache()
    {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), AiModelConfig.class);
    }

    @BeforeEach
    void setUp()
    {
        mapper = mock(AiModelConfigMapper.class);
        modelManager = mock(AiModelManager.class);
        service = new AiModelConfigService(mapper, modelManager, mock(EmbeddingClient.class));
    }

    @Test
    void proxyFlagRequiresConfiguredSiteProxy()
    {
        AiModelConfig row = chat();
        row.setUseProxy(true);

        ServiceException save = assertThrows(ServiceException.class, () -> service.add(row));
        assertTrue(save.getMessage().contains("AI_MODEL_PROXY_URL"), save.getMessage());
        ServiceException test = assertThrows(ServiceException.class, () -> service.test(row));
        assertTrue(test.getMessage().contains("AI_MODEL_PROXY_URL"), test.getMessage());
        verify(mapper, never()).insert(any(AiModelConfig.class));

        when(modelManager.isProxyConfigured()).thenReturn(true);
        service.add(row);
        ArgumentCaptor<AiModelConfig> saved = ArgumentCaptor.forClass(AiModelConfig.class);
        verify(mapper).insert(saved.capture());
        assertEquals(Boolean.TRUE, saved.getValue().getUseProxy());
        assertEquals(Boolean.FALSE, saved.getValue().getIsReasoning());
    }

    @Test
    void flagsAreClearedForTypesThatDoNotUseThem()
    {
        when(modelManager.isProxyConfigured()).thenReturn(true);
        AiModelConfig image = chat();
        image.setModelType("image");
        image.setUseProxy(true);
        image.setIsReasoning(true);
        AiModelConfig embedding = chat();
        embedding.setModelType("embedding");
        embedding.setDimensions(512);
        embedding.setUseProxy(true);
        embedding.setIsReasoning(true);

        service.add(image);
        service.add(embedding);

        ArgumentCaptor<AiModelConfig> saved = ArgumentCaptor.forClass(AiModelConfig.class);
        verify(mapper, org.mockito.Mockito.times(2)).insert(saved.capture());
        List<AiModelConfig> rows = saved.getAllValues();
        assertEquals(Boolean.FALSE, rows.get(0).getUseProxy(), "生图等媒体类型不走统一客户端，代理开关不生效");
        assertEquals(Boolean.FALSE, rows.get(0).getIsReasoning());
        assertEquals(Boolean.TRUE, rows.get(1).getUseProxy(), "向量模型可以走代理");
        assertEquals(Boolean.FALSE, rows.get(1).getIsReasoning(), "向量模型没有采样参数，推理开关不适用");
    }

    @Test
    @SuppressWarnings("unchecked")
    void updatePersistsBothFlags()
    {
        when(modelManager.isProxyConfigured()).thenReturn(true);
        AiModelConfig existing = chat();
        existing.setId(7L);
        when(mapper.selectById(7L)).thenReturn(existing);
        AiModelConfig input = chat();
        input.setId(7L);
        input.setApiKey("sk-****test");
        input.setUseProxy(true);
        input.setIsReasoning(true);

        service.update(input);

        ArgumentCaptor<LambdaUpdateWrapper<AiModelConfig>> wrapper = ArgumentCaptor.forClass(LambdaUpdateWrapper.class);
        verify(mapper).update(isNull(), wrapper.capture());
        String sqlSet = wrapper.getValue().getSqlSet();
        assertTrue(sqlSet.contains("use_proxy="), sqlSet);
        assertTrue(sqlSet.contains("is_reasoning="), sqlSet);
    }

    @Test
    void testPassesBothFlagsToTheModelClient()
    {
        when(modelManager.isProxyConfigured()).thenReturn(true);
        OpenAiChatModel model = mock(OpenAiChatModel.class);
        when(model.call(any(Prompt.class)))
                .thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage("连接成功")))));
        when(modelManager.build(anyString(), anyString(), anyString(), any(), any(), any(), anyBoolean(), anyBoolean()))
                .thenReturn(model);
        AiModelConfig input = chat();
        input.setUseProxy(true);
        input.setIsReasoning(true);

        Map<String, Object> result = service.test(input);

        assertEquals("连接成功", result.get("reply"));
        verify(modelManager).build("https://api.openai.com", "sk-test", "gpt-x", 1.0, 8192, 0.95, true, true);
    }

    @Test
    void rejectedSamplingParamsHintAtTheReasoningSwitch()
    {
        OpenAiChatModel model = mock(OpenAiChatModel.class);
        when(modelManager.build(anyString(), anyString(), anyString(), any(), any(), any(), anyBoolean(), anyBoolean()))
                .thenReturn(model);
        when(model.call(any(Prompt.class))).thenThrow(new IllegalStateException("400 Bad Request: {\"error\":{\"message\":"
                + "\"Unsupported parameter: 'max_tokens' is not supported with this model. Use 'max_completion_tokens' instead.\"}}"));

        ServiceException standard = assertThrows(ServiceException.class, () -> service.test(chat()));
        assertTrue(standard.getMessage().contains("推理模型"), standard.getMessage());

        AiModelConfig reasoning = chat();
        reasoning.setIsReasoning(true);
        ServiceException alreadyOn = assertThrows(ServiceException.class, () -> service.test(reasoning));
        assertFalse(alreadyOn.getMessage().contains("推理模型"), alreadyOn.getMessage());
    }

    @Test
    void embeddingTestPassesProxyFlagToPing()
    {
        when(modelManager.isProxyConfigured()).thenReturn(true);
        EmbeddingClient embeddingClient = mock(EmbeddingClient.class);
        service = new AiModelConfigService(mapper, modelManager, embeddingClient);
        when(embeddingClient.ping(anyString(), anyString(), anyString(), anyInt(), anyBoolean())).thenReturn(1536);
        AiModelConfig input = chat();
        input.setModelType("embedding");
        input.setDimensions(1536);
        input.setUseProxy(true);

        Map<String, Object> result = service.test(input);

        assertEquals("返回 1536 维向量", result.get("reply"));
        verify(embeddingClient).ping("https://api.openai.com", "sk-test", "gpt-x", 1536, true);
    }

    @Test
    void currentExposesProxyAvailabilityForTheForm()
    {
        when(modelManager.isProxyConfigured()).thenReturn(true);
        when(modelManager.getProxyUrl()).thenReturn("http://lxq-google-proxy:7890");

        Map<String, Object> info = service.current();

        assertEquals(Boolean.TRUE, info.get("modelProxyConfigured"));
        assertEquals("http://lxq-google-proxy:7890", info.get("modelProxyUrl"));
    }

    private static AiModelConfig chat()
    {
        AiModelConfig row = new AiModelConfig();
        row.setModelName("GPT对话");
        row.setProvider("custom");
        row.setBaseUrl("https://api.openai.com");
        row.setApiKey("sk-test");
        row.setModelCode("gpt-x");
        row.setModelType("chat");
        row.setTemperature(1.0);
        row.setMaxTokens(8192);
        row.setTopP(0.95);
        return row;
    }
}
