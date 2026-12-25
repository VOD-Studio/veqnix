package com.lxq.cloud.module.ai.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.lxq.cloud.module.ai.entity.AiModelConfig;
import com.lxq.cloud.module.ai.knowledge.service.EmbeddingClient;
import com.lxq.cloud.module.ai.mapper.AiModelConfigMapper;
import com.lxq.common.core.config.ExternalApiConfigProvider;
import com.lxq.common.core.config.SiteIntegrationConfigProvider;
import com.lxq.common.core.config.SiteIntegrationKeys;
import com.lxq.common.core.exception.ServiceException;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.*;

/** 系统内置 API 配置保护（不可删除、固定端点锁定、搜索非互斥、兼容继承脱敏） */
class AiModelConfigServiceBuiltinTest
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

    private static AiModelConfig builtinTavily(Long id, String apiKey)
    {
        AiModelConfig row = new AiModelConfig();
        row.setId(id);
        row.setModelName("Tavily 联网搜索");
        row.setProvider("tavily");
        row.setBaseUrl("https://api.tavily.com/search");
        row.setApiKey(apiKey);
        row.setModelCode("tavily-search");
        row.setModelType("search");
        row.setIsBuiltin(true);
        row.setBuiltinCode(ExternalApiConfigProvider.BUILTIN_TAVILY_SEARCH);
        row.setStatus("0");
        row.setDelFlag("0");
        return row;
    }

    @Test
    void builtinModelCannotBeDeleted()
    {
        when(mapper.selectById(101L)).thenReturn(builtinTavily(101L, "tvly-secret-12345"));
        ServiceException ex = assertThrows(ServiceException.class, () -> service.delete(101L));
        assertTrue(ex.getMessage().contains("不允许删除"));
        verify(mapper, never()).deleteById(any());
    }

    @Test
    void cannotManuallyAddSearchOrWeatherType()
    {
        AiModelConfig search = builtinTavily(null, "tvly-new-key");
        assertThrows(ServiceException.class, () -> service.add(search));

        AiModelConfig weather = new AiModelConfig();
        weather.setModelName("自定义天气");
        weather.setProvider("qweather");
        weather.setModelType("weather");
        weather.setBaseUrl("https://api.qweather.com");
        weather.setApiKey("pem");
        weather.setModelCode("qweather-eddsa");
        assertThrows(ServiceException.class, () -> service.add(weather));
    }

    @Test
    void fixedBuiltinAllowsUpdatingOnlyKeyAndRemarkAndRefreshesManager()
    {
        AiModelConfig existing = builtinTavily(101L, "");
        when(mapper.selectById(101L)).thenReturn(existing);

        AiModelConfig tamper = builtinTavily(101L, "tvly-new-real-key-9999");
        tamper.setModelName("被篡改的名称");
        tamper.setBaseUrl("https://evil.example");
        tamper.setRemark("更新了新密钥");

        service.update(tamper);
        verify(mapper).update(isNull(), any());
        verify(modelManager).refresh();
    }

    @Test
    void enablingSearchDoesNotDisableOtherSearchProviders()
    {
        when(mapper.selectById(101L)).thenReturn(builtinTavily(101L, "tvly-key"));
        service.enable(101L);
        // 仅执行 1 次 update（只启用本行，不禁用另一条 search 记录）
        verify(mapper, times(1)).update(isNull(), any());
        verify(modelManager).refresh();
    }

    @Test
    void getByIdInheritsLegacySecretWhenBuiltinDbKeyIsBlank()
    {
        when(mapper.selectById(101L)).thenReturn(builtinTavily(101L, ""));
        SiteIntegrationConfigProvider legacy = key -> SiteIntegrationKeys.GROUP_BOT_SEARCH_KEY.equals(key)
                ? Optional.of("tvly-legacy-secret-xb03") : Optional.empty();
        ReflectionTestUtils.setField(service, "integrationConfig", legacy);

        AiModelConfig loaded = service.getById(101L);
        assertNotNull(loaded);
        assertEquals("legacy", loaded.getKeySource());
        assertEquals("tvl****xb03", loaded.getApiKey());
        assertTrue(Boolean.TRUE.equals(loaded.getFixedEndpoint()));
    }

    @Test
    void qweatherUpdateRejectsSsrfHostAndInvalidKid()
    {
        AiModelConfig existing = new AiModelConfig();
        existing.setId(103L);
        existing.setModelName("和风天气");
        existing.setProvider("qweather");
        existing.setModelType("weather");
        existing.setModelCode("qweather-eddsa");
        existing.setIsBuiltin(true);
        existing.setBuiltinCode(ExternalApiConfigProvider.BUILTIN_QWEATHER);
        existing.setStatus("0");
        existing.setDelFlag("0");
        when(mapper.selectById(103L)).thenReturn(existing);

        AiModelConfig badHost = new AiModelConfig();
        badHost.setId(103L);
        badHost.setBaseUrl("http://127.0.0.1:8080");
        assertThrows(ServiceException.class, () -> service.update(badHost));

        AiModelConfig badKid = new AiModelConfig();
        badKid.setId(103L);
        badKid.setBaseUrl("https://demo.re.qweatherapi.com");
        badKid.setExtraConfig("{\"kid\":\"bad kid!\",\"sub\":\"ok\"}");
        assertThrows(ServiceException.class, () -> service.update(badKid));
    }
}
