package com.lxq.cloud.module.ai.service;

import com.lxq.cloud.module.ai.entity.AiModelConfig;
import com.lxq.cloud.module.ai.mapper.AiModelConfigMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

class AiModelManagerTest
{
    private AiModelManager manager;

    private StubUpstream upstream;

    @BeforeEach
    void setUp()
    {
        manager = spy(new AiModelManager(mock(AiModelConfigMapper.class), new AiUsageRecorder(mock(com.lxq.cloud.module.ai.mapper.AiUsageMapper.class))));
        doReturn(null).when(manager).activeRow(anyString());
        ReflectionTestUtils.setField(manager, "fallbackBaseUrl", "https://example.invalid");
        ReflectionTestUtils.setField(manager, "fallbackApiKey", "test-key");
        ReflectionTestUtils.setField(manager, "fallbackModel", "fallback");
        ReflectionTestUtils.setField(manager, "fallbackTemperature", 1.0);
        ReflectionTestUtils.setField(manager, "fallbackMaxTokens", 8192);
    }

    @AfterEach
    void stopUpstream()
    {
        if (upstream != null)
        {
            upstream.close();
        }
    }

    @Test
    void refreshReusesChatAndVisionClientsWhileSettingsAreUnchanged()
    {
        doAnswer(ignored -> model(1L, "chat")).when(manager).activeRow("chat");
        doAnswer(ignored -> model(2L, "vision")).when(manager).activeRow("vision");
        manager.refresh();
        ChatModel firstChat = manager.getCurrent();
        ChatModel firstVision = manager.getVision();

        // 120 unchanged database snapshots represent one hour of scheduled refreshes.
        for (int refresh = 0; refresh < 120; refresh++)
        {
            manager.scheduledRefresh();
        }

        verify(manager, times(2)).build(anyString(), anyString(), anyString(), any(), any(), any(), anyBoolean(), anyBoolean());
        assertSame(firstChat, manager.getCurrent());
        assertSame(firstVision, manager.getVision());
    }

    @Test
    void refreshRebuildsEditedSettingsAndKeepsLastWorkingClientOnFailure()
    {
        AiModelConfig chat = model(1L, "chat");
        doReturn(chat).when(manager).activeRow("chat");
        manager.refresh();
        ChatModel first = manager.getCurrent();

        chat.setApiKey("rotated-key");
        manager.refresh();
        ChatModel rotated = manager.getCurrent();
        assertNotSame(first, rotated);

        chat.setApiKey("invalid-key");
        doThrow(new IllegalArgumentException("bad config")).when(manager)
                .build(anyString(), eq("invalid-key"), anyString(), any(), any(), any(), anyBoolean(), anyBoolean());
        manager.refresh();
        assertSame(rotated, manager.getCurrent());
        assertEquals("chat", manager.getActiveModelCode());
    }

    @Test
    void refreshKeepsFallbackClientAndClearsDisabledVision()
    {
        doReturn(model(2L, "vision")).when(manager).activeRow("vision");
        ChatModel fallback = manager.getCurrent();
        manager.refresh();
        assertSame(fallback, manager.getCurrent());

        doReturn(null).when(manager).activeRow("vision");
        manager.refresh();
        assertNull(manager.getVision());
        assertEquals("", manager.getVisionSource());
        assertEquals("", manager.getVisionModelCode());
        assertSame(fallback, manager.getCurrent());
    }

    @Test
    void proxyFlagRoutesBothBlockingAndStreamingRequestsThroughTheSiteProxy() throws IOException
    {
        useStubAsProxy();

        ChatModel model = manager.build("http://model.invalid", "sk-test", "gpt-x", 1.0, 64, 0.5, true, false);

        // 端点主机不可解析：只有请求真的交给了代理，才可能到达假上游
        assertEquals("连接成功", textOf(model.call(new Prompt("你好"))));
        List<String> parts = model.stream(new Prompt("你好"))
                .map(AiModelManagerTest::textOf)
                .collectList().block(Duration.ofSeconds(10));
        assertNotNull(parts);
        assertTrue(String.join("", parts).contains("连接成功"), parts.toString());

        assertEquals(List.of("POST http://model.invalid/v1/chat/completions", "POST http://model.invalid/v1/chat/completions"),
                upstream.requestLines);
        assertEquals(List.of("Bearer sk-test", "Bearer sk-test"), upstream.authorizations);
        assertFalse(upstream.bodies.get(0).contains("\"stream\":true"));
        assertTrue(upstream.bodies.get(1).contains("\"stream\":true"));
    }

    @Test
    void proxyFlagWithoutConfiguredSiteProxyIsRejected()
    {
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> manager.build("https://api.openai.com", "sk-test", "gpt-x", 1.0, 64, 0.5, true, false));
        assertTrue(e.getMessage().contains("AI_MODEL_PROXY_URL"), e.getMessage());
    }

    @Test
    void siteProxyAcceptsOnlyBareHttpHostAndPort()
    {
        assertNull(AiModelManager.buildProxyClient(null));
        assertNull(AiModelManager.buildProxyClient("  "));
        assertNotNull(AiModelManager.buildProxyClient("http://lxq-google-proxy:7890"));
        assertNotNull(AiModelManager.buildProxyClient(" http://127.0.0.1:7890/ "));
        for (String bad : List.of("https://127.0.0.1:7890", "http://user:secret@127.0.0.1:7890",
                "http://127.0.0.1:7890/path", "http://127.0.0.1", "http://127.0.0.1:70000", "socks5://127.0.0.1:1080"))
        {
            IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                    () -> AiModelManager.buildProxyClient(bad));
            assertEquals("ai.model.proxy-url 必须是 http://主机:端口", e.getMessage());
        }
    }

    @Test
    void invalidSiteProxyStopsStartupInsteadOfSilentlyGoingDirect()
    {
        ReflectionTestUtils.setField(manager, "proxyUrl", "http://user:secret@127.0.0.1:7890");
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, manager::init);
        assertEquals("ai.model.proxy-url 必须是 http://主机:端口", e.getMessage());
        assertFalse(manager.isProxyConfigured());
    }

    @Test
    void blankSiteProxyKeepsEveryModelDirect()
    {
        ReflectionTestUtils.setField(manager, "proxyUrl", "");
        manager.init();
        assertFalse(manager.isProxyConfigured());
        assertNull(manager.proxyHttpClient());
        assertEquals("", manager.getProxyUrl());
    }

    @Test
    void enabledRowAskingForMissingProxyFallsBackToBuiltInModel() throws IOException
    {
        upstream = new StubUpstream();
        AiModelConfig chat = model(1L, "chat");
        chat.setUseProxy(true);
        doReturn(chat).when(manager).activeRow("chat");

        // 站点后来撤掉了代理：启动时回退兜底模型，而不是带着"要走代理"的配置直连出去
        manager.init();

        assertEquals("NACOS兜底", manager.getCurrentSource());
        assertEquals("fallback", manager.getCurrent().getDefaultOptions().getModel());
    }

    @Test
    void reasoningModelSendsMaxCompletionTokensAndNoSamplingParams() throws IOException
    {
        upstream = new StubUpstream();
        ChatModel model = manager.build(upstream.url(), "sk-test", "gpt-x", 0.7, 4096, 0.9, false, true);

        assertEquals("连接成功", textOf(model.call(new Prompt("你好"))));

        String body = upstream.lastBody();
        assertTrue(body.contains("\"model\":\"gpt-x\""), body);
        assertTrue(body.contains("\"max_completion_tokens\":4096"), body);
        assertFalse(body.contains("\"max_tokens\""), body);
        assertFalse(body.contains("\"temperature\""), body);
        assertFalse(body.contains("\"top_p\""), body);
    }

    @Test
    void standardModelKeepsSendingMaxTokensWithSamplingParams() throws IOException
    {
        upstream = new StubUpstream();
        ChatModel model = manager.build(upstream.url(), "sk-test", "gpt-x", 0.7, 4096, 0.9, false, false);

        model.call(new Prompt("你好"));

        String body = upstream.lastBody();
        assertTrue(body.contains("\"max_tokens\":4096"), body);
        assertTrue(body.contains("\"temperature\":0.7"), body);
        assertTrue(body.contains("\"top_p\":0.9"), body);
        assertFalse(body.contains("max_completion_tokens"), body);
    }

    @Test
    void standardModelWithoutSamplingValuesKeepsBuiltInDefaults() throws IOException
    {
        upstream = new StubUpstream();

        manager.build(upstream.url(), "sk-test", "gpt-x", null, null, null, false, false).call(new Prompt("你好"));

        String body = upstream.lastBody();
        assertTrue(body.contains("\"temperature\":1.0"), body);
        assertTrue(body.contains("\"max_tokens\":8192"), body);
        assertFalse(body.contains("\"top_p\""), body);
    }

    @Test
    void togglingAFlagRebuildsTheActiveClient() throws IOException
    {
        useStubAsProxy();
        AiModelConfig chat = model(1L, "chat");
        doReturn(chat).when(manager).activeRow("chat");
        manager.refresh();
        ChatModel first = manager.getCurrent();

        chat.setIsReasoning(true);
        manager.refresh();
        ChatModel reasoning = manager.getCurrent();
        assertNotSame(first, reasoning);

        chat.setUseProxy(true);
        manager.refresh();
        ChatModel proxied = manager.getCurrent();
        assertNotSame(reasoning, proxied);

        manager.scheduledRefresh();
        assertSame(proxied, manager.getCurrent());
    }

    @Test
    void embeddingSnapshotCarriesTheProxyFlag()
    {
        AiModelConfig row = model(3L, "embedding");
        row.setDimensions(512);
        row.setUseProxy(true);
        doReturn(row).when(manager).activeRow("embedding");

        manager.refresh();
        assertTrue(manager.getEmbedding().useProxy());

        row.setUseProxy(false);
        manager.refresh();
        assertFalse(manager.getEmbedding().useProxy());
    }

    /** 把假上游配成站点出站代理（它不转发，只记录收到的请求） */
    private void useStubAsProxy() throws IOException
    {
        upstream = new StubUpstream();
        ReflectionTestUtils.setField(manager, "proxyUrl", upstream.url());
        manager.init();
        assertTrue(manager.isProxyConfigured());
        assertEquals(upstream.url(), manager.getProxyUrl());
    }

    @Test
    void aSingleCompatibilityFailureCannotDisableAnotherTurn() throws IOException
    {
        upstream = new StubUpstream();
        AiModelConfig row = model(1, "test");
        row.setBaseUrl(upstream.url());
        doReturn(row).when(manager).activeRow("chat");
        manager.refresh();
        var model = manager.botChat();
        class Check { @org.springframework.ai.tool.annotation.Tool(description = "test") public String probe() { return "ok"; } }
        var tools = List.of(org.springframework.ai.support.ToolCallbacks.from(new Check()));
        upstream.errors.add("This model does not support tools");
        assertThrows(BotChatModel.ToolsUnavailable.class,
                () -> model.reply("test", "query", tools, () -> false, List.of(), true));
        assertEquals("TEXT_ONLY", model.mode());
        assertEquals(1, upstream.bodies.size());
        model.reply("test", "query", tools, () -> false, List.of(), true);
        assertEquals("DEFAULT", model.mode());
        assertTrue(upstream.bodies.get(1).contains("\"tools\""));
    }

    @Test
    void botSwitchesModelsAndNegotiatesOnlyOnExplicitToolErrors() throws IOException
    {
        upstream = new StubUpstream();
        AiModelConfig row = model(1, "deepseek-chat");
        row.setBaseUrl(upstream.url());
        doReturn(row).when(manager).activeRow("chat");
        manager.refresh();
        manager.botChat().test();
        assertTrue(upstream.bodies.get(0).contains("deepseek-chat"));
        row.setModelCode("gpt-test");
        row.setIsReasoning(true);
        manager.refresh();
        upstream.errors.add("On this model, function tools conflict with the default 'reasoning_effort' in Chat Completions.");
        var result = manager.botChat().test();
        assertEquals("NO_REASONING", result.get("mode"));
        var json = new com.fasterxml.jackson.databind.ObjectMapper().readTree(upstream.bodies.get(2));
        assertEquals("gpt-test", json.path("model").asText());
        assertEquals("none", json.path("reasoning_effort").asText());
        assertTrue(json.has("max_completion_tokens"));
        assertFalse(json.has("max_tokens"));
        assertTrue(json.path("tools").size() > 0);
        manager.refresh();
        assertEquals("NO_REASONING", manager.botChat().mode());
        row.setModelCode("other");
        manager.refresh();
        assertEquals("DEFAULT", manager.botChat().mode());
        upstream.errors.add("This model does not support tools");
        assertEquals("TEXT_ONLY", manager.botChat().test().get("mode"));
        assertFalse(upstream.bodies.get(4).contains("\"tools\""));
        upstream.status = 401;
        assertThrows(com.lxq.common.core.exception.ServiceException.class, () -> manager.botChat().test());
        assertEquals(6, upstream.bodies.size());
        doReturn(null).when(manager).activeRow("chat");
        manager.refresh();
        assertThrows(com.lxq.common.core.exception.ServiceException.class, manager::botChat);
    }

    @Test
    void noReplayAfterAnActionOrOnUnrelatedBadParameters() throws IOException
    {
        upstream = new StubUpstream();
        AiModelConfig row = model(1, "test");
        row.setBaseUrl(upstream.url());
        doReturn(row).when(manager).activeRow("chat");
        manager.refresh();
        upstream.errors.add("tools not supported");
        assertThrows(RuntimeException.class, () -> manager.botChat().reply("test", "hi", List.of(), () -> true));
        assertEquals(1, upstream.bodies.size());
        upstream.errors.add("invalid tool schema");
        assertThrows(RuntimeException.class, () -> manager.botChat().test());
        assertEquals(2, upstream.bodies.size());
    }

    @Test
    void reasoningConflictUsesStatelessResponsesAndCompletesToolTurn() throws IOException
    {
        upstream = new StubUpstream();
        var model = manager.build(upstream.url(), "dummy", "gpt-test", null, 4096, null, false, true);
        var adapter = new ResponsesToolClient(java.net.http.HttpClient.newHttpClient(), upstream.url(), "dummy", "gpt-test", 4096, mock(AiUsageRecorder.class));
        var bot = new BotChatModel(model, "gpt-test", adapter);
        upstream.errors.add("function tools conflict with the default 'reasoning_effort'");
        upstream.replies.add("""
                {"status":"completed","output":[{"type":"reasoning","encrypted_content":"opaque"},
                 {"type":"function_call","name":"health_check","call_id":"call1","arguments":"{}"}]}
                """);
        upstream.replies.add("""
                {"status":"completed","output":[{"type":"message","content":[{"type":"output_text","text":"OK"}]}]}
                """);
        assertEquals(true, bot.test().get("toolCalled"));
        assertEquals("RESPONSES", bot.mode());
        assertEquals(List.of("POST /v1/chat/completions", "POST /v1/responses", "POST /v1/responses"), upstream.requestLines);
        var request = new com.fasterxml.jackson.databind.ObjectMapper().readTree(upstream.bodies.get(2));
        assertFalse(request.get("store").asBoolean());
        assertEquals("opaque", request.at("/input/1/encrypted_content").asText());
        assertEquals("function_call_output", request.at("/input/3/type").asText());
        assertEquals("\"ok\"", request.at("/input/3/output").asText()); // Spring AI serializes tool return values as JSON.
        assertEquals("call1", request.at("/input/3/call_id").asText());
        upstream.replies.add("""
                {"status":"completed","output":[{"type":"function_call","name":"unauthorized","call_id":"a","arguments":"{}"}]}
                """);
        assertThrows(IllegalStateException.class, () -> bot.reply("system", "hi", List.of(), () -> false));
        assertEquals(4, upstream.bodies.size());
    }

    private static String textOf(ChatResponse response)
    {
        return response.getResult() == null || response.getResult().getOutput().getText() == null
                ? "" : response.getResult().getOutput().getText();
    }

    private static AiModelConfig model(long id, String code)
    {
        AiModelConfig row = new AiModelConfig();
        row.setId(id);
        row.setModelName(code);
        row.setModelCode(code);
        row.setBaseUrl("https://example.invalid");
        row.setApiKey("test-key");
        return row;
    }
}
