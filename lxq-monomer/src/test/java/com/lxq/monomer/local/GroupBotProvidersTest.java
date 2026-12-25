package com.lxq.monomer.local;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.ai.entity.AiModelConfig;
import com.lxq.cloud.module.ai.service.AiModelManager;
import com.lxq.cloud.module.im.group.bot.ImGroupBotAiGateway.*;
import com.lxq.cloud.module.im.group.bot.ImGroupBotCapability.BotActionContext;
import com.lxq.cloud.module.im.group.service.ImGroupMessageService;
import com.lxq.cloud.module.im.service.ImMessageContentValidator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;

import javax.sound.sampled.AudioFileFormat;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import java.io.*;
import java.net.http.*;
import java.nio.file.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class GroupBotProvidersTest
{
    private final ObjectMapper json = new ObjectMapper();
    private final ImGroupMessageService messages = mock(ImGroupMessageService.class);
    private final GroupScopeTools scope = mock(GroupScopeTools.class);
    private final MockEnvironment env = new MockEnvironment();
    private final List<Object> events = new ArrayList<>();
    private final GroupBotProviders providers = new GroupBotProviders(env,null,messages,null,json,events::add,null);
    private final HttpClient client = mock(HttpClient.class);
    private final BotRequest request = new BotRequest(8L,"群","助手",6L,"成员","生成","",List.of(),
            new BotActionContext(8L,"群",6L,"成员",3,101L,null),List.of());

    @Test @SuppressWarnings("unchecked")
    void compatibleResponsesProduceValidChatMessagesAndReadOnlyAnalysis(@TempDir Path root) throws Exception
    {
        env.setProperty("file.path",root.toString());
        env.setProperty("GROUP_BOT_MEDIA_BASE","https://mock.invalid/v1/");
        env.setProperty("GROUP_BOT_MEDIA_KEY","example");
        for (String name : List.of("IMAGE","VOICE","VIDEO","TRANSCRIBE","VISION"))
            env.setProperty("GROUP_BOT_" + name + "_MODEL","test");
        ReflectionTestUtils.setField(providers,"http",client);
        var wav = new ByteArrayOutputStream();
        try (var audio = new AudioInputStream(new ByteArrayInputStream(new byte[16000]),
                new AudioFormat(8000,16,1,true,false),8000))
        {
            AudioSystem.write(audio,AudioFileFormat.Type.WAVE,wav);
        }
        String png = "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=";
        var paths = new ArrayList<String>();
        when(client.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenAnswer(i -> {
            HttpRequest req = i.getArgument(0);
            assertEquals("mock.invalid",req.uri().getHost());
            assertEquals("Bearer example",req.headers().firstValue("Authorization").orElseThrow());
            String path = req.uri().getPath();
            paths.add(path);
            byte[] body = switch (path)
            {
                case "/v1/images/generations" -> json.writeValueAsBytes(Map.of("data",List.of(Map.of("b64_json",png))));
                case "/v1/audio/speech" -> wav.toByteArray();
                case "/v1/videos" -> json.writeValueAsBytes(Map.of("id","demo","status","completed"));
                case "/v1/videos/demo/content" -> new byte[]{0,0,0,16,'f','t','y','p','i','s','o','m',0,0,0,0};
                case "/v1/audio/transcriptions" -> {
                    assertTrue(req.headers().firstValue("Content-Type").orElseThrow().startsWith("multipart/form-data"));
                    yield json.writeValueAsBytes(Map.of("text","你好"));
                }
                case "/v1/chat/completions" -> json.writeValueAsBytes(Map.of("choices",
                        List.of(Map.of("message",Map.of("content","分析内容")))));
                default -> throw new AssertionError(path);
            };
            HttpResponse<InputStream> response = mock(HttpResponse.class);
            when(response.statusCode()).thenReturn(200);
            when(response.body()).thenReturn(new ByteArrayInputStream(body));
            return response;
        });
        var types = new ArrayList<Integer>();
        doAnswer(i -> {
            String content = i.getArgument(2);
            int type = i.getArgument(3);
            new ImMessageContentValidator(json).validateMessageType(type,content);
            String url = json.readTree(content).get("url").asText();
            assertTrue(url.startsWith("/file/statics/group-bot/"));
            assertTrue(Files.isRegularFile(root.resolve(url.substring("/file/statics/".length()))));
            types.add(type);
            return null;
        }).when(messages).sendBotMedia(eq(8L),eq(6L),anyString(),anyInt(),eq("bot-media-101"),isNull());
        for (String kind : List.of("image","voice","video"))
            assertTrue(providers.generate(request,scope,kind,"测试").startsWith("已发送"));
        assertEquals(List.of(2,3,6),types);
        assertEquals(1, events.size());
        var stored = (com.lxq.common.core.event.PublicImageStored) events.get(0);
        assertTrue(Files.isRegularFile(stored.source()));
        assertTrue(stored.source().getFileName().toString().endsWith(".png"));
        assertEquals("你好",providers.understand(new Clip("audio/wav",wav.toByteArray(),"a.wav"),"转写"));
        assertEquals("分析内容",providers.understand(new Clip("video/mp4",new byte[]{1},"v.mp4"),"分析"));
        assertEquals(6,paths.size());
        verify(scope,times(3)).checkCaller();
    }

    @Test void unavailableServiceDoesNotSendMediaOrInventNews()
    {
        assertTrue(providers.lookup("news","测试").contains("未配置"));
        assertTrue(providers.generate(request,scope,"image","测试").contains("未配置"));
        verifyNoInteractions(messages);
    }

    @Test @SuppressWarnings("unchecked")
    void tavilyQuotaExhaustionFallsBackToDeepSeekAndSkipsTavilyBriefly() throws Exception
    {
        env.setProperty("GROUP_BOT_SEARCH_KEY","tavily-key");
        env.setProperty("GROUP_BOT_DEEPSEEK_SEARCH_KEY","deepseek-key");
        ReflectionTestUtils.setField(providers,"http",client);
        var hosts = new ArrayList<String>();
        when(client.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenAnswer(i -> {
            HttpRequest request = i.getArgument(0);
            String host = request.uri().getHost();
            hosts.add(host);
            HttpResponse<InputStream> response = mock(HttpResponse.class);
            if ("api.tavily.com".equals(host))
            {
                assertEquals("Bearer tavily-key",request.headers().firstValue("Authorization").orElseThrow());
                when(response.statusCode()).thenReturn(432);
                when(response.body()).thenReturn(new ByteArrayInputStream(new byte[0]));
            }
            else
            {
                assertEquals("api.deepseek.com",host);
                assertEquals("/v1/tools/search",request.uri().getPath());
                assertEquals("Bearer deepseek-key",request.headers().firstValue("Authorization").orElseThrow());
                when(response.statusCode()).thenReturn(200);
                when(response.body()).thenReturn(new ByteArrayInputStream(json.writeValueAsBytes(Map.of("results",
                        List.of(Map.of("title","新闻标题","url","https://example.com/a",
                                "date","2026-12-24T00:00:00+00:00","summary","新闻摘要","snippet","短摘要"))))));
            }
            return response;
        });
        String result = providers.lookup("news","最新消息");
        assertTrue(result.contains("新闻标题"));
        assertTrue(result.contains("https://example.com/a"));
        assertTrue(result.contains("新闻摘要"));
        assertEquals(List.of("api.tavily.com","api.deepseek.com"),hosts);
        assertTrue(providers.lookup("search","再次查询").contains("新闻标题"));
        assertEquals(List.of("api.tavily.com","api.deepseek.com","api.deepseek.com"),hosts);
    }

    @Test @SuppressWarnings("unchecked")
    void deepSeekSearchReusesActiveDeepSeekModelKey() throws Exception
    {
        var row = new AiModelConfig();
        row.setBaseUrl("https://api.deepseek.com");
        row.setApiKey("model-key");
        var aiModels = mock(AiModelManager.class);
        when(aiModels.activeRow("chat")).thenReturn(row);
        var searchProviders = new GroupBotProviders(env,null,messages,null,json,events::add,aiModels);
        ReflectionTestUtils.setField(searchProviders,"http",client);
        when(client.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenAnswer(i -> {
            HttpRequest request = i.getArgument(0);
            assertEquals("api.deepseek.com",request.uri().getHost());
            assertEquals("Bearer model-key",request.headers().firstValue("Authorization").orElseThrow());
            HttpResponse<InputStream> response = mock(HttpResponse.class);
            when(response.statusCode()).thenReturn(200);
            when(response.body()).thenReturn(new ByteArrayInputStream(json.writeValueAsBytes(Map.of("results",
                    List.of(Map.of("title","结果","url","https://example.com/b","summary","摘要"))))));
            return response;
        });
        String result = searchProviders.lookup("search","测试");
        assertTrue(result.contains("结果"));
        assertTrue(result.contains("https://example.com/b"));
        assertTrue(result.contains("摘要"));
    }

    @Test
    void featureToggleOffBlocksSearchWeatherAndMediaCapabilities()
    {
        env.setProperty("GROUP_BOT_SEARCH_KEY", "tavily-key");
        env.setProperty("GROUP_BOT_MEDIA_BASE", "https://mock.invalid/v1");
        env.setProperty("GROUP_BOT_MEDIA_KEY", "media-key");
        env.setProperty("GROUP_BOT_IMAGE_MODEL", "img-1");
        env.setProperty("GROUP_BOT_TRANSCRIBE_MODEL", "whisper-1");

        com.lxq.common.core.config.SiteIntegrationConfigProvider toggles = key ->
                key.startsWith("feature.") ? Optional.of("false") : Optional.empty();
        ReflectionTestUtils.setField(providers, "integrationConfig", toggles);

        assertTrue(providers.lookup("search", "最新新闻").contains("已 在后台关闭".replace(" ", "")));
        assertTrue(providers.lookup("weather", "北京 北京").contains("已在后台关闭"));
        assertFalse(providers.configured("image"));
        assertTrue(providers.generate(request, scope, "image", "画一只猫").contains("已在后台关闭"));
        assertThrows(IllegalStateException.class, () -> providers.transcribe(new Clip("audio/wav", new byte[]{1, 2}, "a.wav")));
    }
}
