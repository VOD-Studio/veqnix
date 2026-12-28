package com.lxq.cloud.module.ai.knowledge.service;

import com.lxq.cloud.module.ai.service.AiModelManager;
import com.lxq.cloud.module.ai.service.AiModelManager.EmbeddingSpec;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ProxySelector;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 向量客户端：响应解析、批切分、断路器、模型切换复位（用 JDK 自带 HttpServer 当假的 /v1/embeddings 端点） */
class EmbeddingClientTest
{
    private HttpServer server;

    private final AtomicInteger requests = new AtomicInteger();

    private final List<String> paths = new ArrayList<>();

    /** 请求行里的目标地址：直连是路径，经代理转发时是带主机名的绝对地址 */
    private final List<String> requestTargets = new ArrayList<>();

    private volatile int status = 200;

    private volatile boolean reverseOrder;

    private volatile int dimInResponse = 4;

    private AiModelManager modelManager;

    private EmbeddingClient client;

    private String baseUrl;

    private EmbeddingSpec spec(String modelCode, int dimensions)
    {
        return new EmbeddingSpec(baseUrl, "sk-test", modelCode, dimensions, "DB#1:测试向量", false);
    }

    @BeforeEach
    void start() throws IOException
    {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange ->
        {
            requests.incrementAndGet();
            synchronized (paths)
            {
                paths.add(exchange.getRequestURI().getPath());
                requestTargets.add(exchange.getRequestURI().toString());
            }
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            // 按 input 条数造向量：第 i 条 = 单位向量（第 i%dim 维为 2，归一化后为 1）
            int count = body.split("\"input\":\\[")[1].split("]")[0].split("\",\"", -1).length;
            StringBuilder data = new StringBuilder();
            for (int i = 0; i < count; i++)
            {
                int index = reverseOrder ? count - 1 - i : i;
                StringBuilder vec = new StringBuilder();
                for (int d = 0; d < dimInResponse; d++)
                {
                    vec.append(d > 0 ? "," : "").append(index % dimInResponse == d ? "2.0" : "0.0");
                }
                data.append(i > 0 ? "," : "").append("{\"index\":").append(index).append(",\"embedding\":[").append(vec).append("]}");
            }
            String json = status == 200 ? "{\"data\":[" + data + "]}" : "{\"error\":\"boom\"}";
            byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream out = exchange.getResponseBody())
            {
                out.write(bytes);
            }
        });
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
        modelManager = mock(AiModelManager.class);
        when(modelManager.getEmbedding()).thenReturn(spec("fake-embed", 4));
        client = new EmbeddingClient(modelManager);
    }

    @AfterEach
    void stop()
    {
        server.stop(0);
    }

    @Test
    void noEnabledEmbeddingModelMeansNotConfigured()
    {
        when(modelManager.getEmbedding()).thenReturn(null);
        assertFalse(client.isConfigured());
        assertFalse(client.isAvailable());
        assertNull(client.signature());
        assertEquals(0, client.dimensions());
        EmbeddingClient.EmbeddingException e = assertThrows(EmbeddingClient.EmbeddingException.class, () -> client.embedOne("x"));
        assertTrue(e.getMessage().contains("模型配置"), e.getMessage());
        assertEquals(0, requests.get(), "没有启用模型时不应发任何请求");
    }

    @Test
    void signatureIsModelCodeAndDimensions()
    {
        assertEquals("fake-embed:4", client.signature());
        assertEquals(4, client.dimensions());
    }

    @Test
    void requestGoesToV1EmbeddingsAndTrailingV1IsNotDoubled()
    {
        client.embedOne("a");
        // 管理员在模型配置里把端点填成 .../v1 时，归一化后仍只拼一次 /v1
        when(modelManager.getEmbedding()).thenReturn(
                new EmbeddingSpec(AiModelManager.normalizeBaseUrl(baseUrl + "/v1"), "sk", "fake-embed", 4, "DB#1:x", false));
        client.embedOne("b");
        synchronized (paths)
        {
            assertEquals(List.of("/v1/embeddings", "/v1/embeddings"), paths);
        }
    }

    @Test
    void batchesAreSplitByTenAndVectorsAreNormalized()
    {
        List<String> texts = new ArrayList<>();
        for (int i = 0; i < 25; i++)
        {
            texts.add("文本" + i);
        }
        List<float[]> vectors = client.embedBatch(texts);
        assertEquals(25, vectors.size());
        assertEquals(3, requests.get(), "25 条按每批 10 条应拆成 3 次请求");
        for (float[] vector : vectors)
        {
            double norm = 0;
            for (float v : vector)
            {
                norm += v * v;
            }
            assertEquals(1.0, norm, 1e-6, "应已 L2 归一化");
        }
    }

    @Test
    void responseOrderIsRestoredByIndex()
    {
        reverseOrder = true;
        List<float[]> vectors = client.embedBatch(List.of("a", "b", "c"));
        // 服务端倒序返回，第 i 条输入应得到第 i 维为 1 的向量
        assertEquals(1.0f, vectors.get(0)[0], 1e-6);
        assertEquals(1.0f, vectors.get(1)[1], 1e-6);
        assertEquals(1.0f, vectors.get(2)[2], 1e-6);
    }

    @Test
    void dimensionMismatchIsRejectedNotStored()
    {
        dimInResponse = 5;
        EmbeddingClient.EmbeddingException e = assertThrows(EmbeddingClient.EmbeddingException.class, () -> client.embedOne("x"));
        assertTrue(e.getMessage().contains("维度") && e.getMessage().contains("5"), e.getMessage());
    }

    @Test
    void httpErrorSurfacesAsEmbeddingException()
    {
        status = 500;
        EmbeddingClient.EmbeddingException e = assertThrows(EmbeddingClient.EmbeddingException.class, () -> client.embedOne("x"));
        assertTrue(e.getMessage().contains("500"), e.getMessage());
    }

    @Test
    void breakerOpensAfterConsecutiveFailuresAndShortCircuits()
    {
        status = 500;
        for (int i = 0; i < EmbeddingClient.BREAKER_THRESHOLD; i++)
        {
            assertThrows(EmbeddingClient.EmbeddingException.class, () -> client.embedOne("x"));
        }
        assertEquals(EmbeddingClient.BREAKER_THRESHOLD, requests.get());
        assertFalse(client.isAvailable(), "熔断期内不可用");
        EmbeddingClient.EmbeddingException e = assertThrows(EmbeddingClient.EmbeddingException.class, () -> client.embedOne("x"));
        assertTrue(e.getMessage().contains("熔断"), e.getMessage());
        assertEquals(EmbeddingClient.BREAKER_THRESHOLD, requests.get(), "熔断期内不应再发请求");
    }

    @Test
    void switchingModelResetsTheBreaker()
    {
        status = 500;
        for (int i = 0; i < EmbeddingClient.BREAKER_THRESHOLD; i++)
        {
            assertThrows(EmbeddingClient.EmbeddingException.class, () -> client.embedOne("x"));
        }
        assertFalse(client.isAvailable());
        // 管理员换了一个向量模型：旧模型的熔断不应牵连新模型
        status = 200;
        when(modelManager.getEmbedding()).thenReturn(spec("another-embed", 4));
        assertTrue(client.isAvailable());
        assertEquals(1.0f, client.embedOne("ok")[0], 1e-6);
    }

    @Test
    void successResetsFailureCounter()
    {
        status = 500;
        for (int i = 0; i < EmbeddingClient.BREAKER_THRESHOLD - 1; i++)
        {
            assertThrows(EmbeddingClient.EmbeddingException.class, () -> client.embedOne("x"));
        }
        status = 200;
        client.embedOne("ok");
        status = 500;
        for (int i = 0; i < EmbeddingClient.BREAKER_THRESHOLD - 1; i++)
        {
            assertThrows(EmbeddingClient.EmbeddingException.class, () -> client.embedOne("x"));
        }
        assertTrue(client.isAvailable(), "成功过一次后失败计数应清零，不应熔断");
    }

    @Test
    void pingReportsActualDimensionAndIgnoresBreaker()
    {
        assertEquals(4, client.ping(baseUrl, "sk-test", "fake-embed", 4, false));
        // 模型配置页测试连接不依赖启用状态，也不受断路器影响
        status = 500;
        for (int i = 0; i < EmbeddingClient.BREAKER_THRESHOLD; i++)
        {
            assertThrows(EmbeddingClient.EmbeddingException.class, () -> client.embedOne("x"));
        }
        status = 200;
        assertEquals(4, client.ping(baseUrl, "sk-test", "fake-embed", 4, false));
        dimInResponse = 8;
        EmbeddingClient.EmbeddingException e = assertThrows(EmbeddingClient.EmbeddingException.class,
                () -> client.ping(baseUrl, "sk-test", "fake-embed", 4, false));
        assertTrue(e.getMessage().contains("8"), e.getMessage());
    }

    @Test
    void proxyFlagSendsTheRequestThroughTheSiteProxy()
    {
        HttpClient proxyClient = HttpClient.newBuilder()
                .proxy(ProxySelector.of(new InetSocketAddress("127.0.0.1", server.getAddress().getPort())))
                .build();
        when(modelManager.proxyHttpClient()).thenReturn(proxyClient);
        // 端点主机根本不可解析：只有请求真的交给了代理，才可能到达这个假上游
        when(modelManager.getEmbedding()).thenReturn(
                new EmbeddingSpec("http://embed.invalid", "sk-test", "fake-embed", 4, "DB#1:测试向量", true));

        assertEquals(1.0f, client.embedOne("ok")[0], 1e-6);
        assertEquals(4, client.ping("http://embed.invalid", "sk-test", "fake-embed", 4, true));

        synchronized (paths)
        {
            assertEquals(List.of("http://embed.invalid/v1/embeddings", "http://embed.invalid/v1/embeddings"), requestTargets);
        }
    }

    @Test
    void proxyFlagWithoutConfiguredSiteProxyFailsClearlyInsteadOfGoingDirect()
    {
        when(modelManager.getEmbedding()).thenReturn(
                new EmbeddingSpec("https://embed.invalid", "sk-test", "fake-embed", 4, "DB#1:测试向量", true));

        EmbeddingClient.EmbeddingException e = assertThrows(EmbeddingClient.EmbeddingException.class, () -> client.embedOne("x"));

        assertTrue(e.getMessage().contains("AI_MODEL_PROXY_URL"), e.getMessage());
        assertEquals(0, requests.get(), "没有站点代理时不应退回直连");
    }

    @Test
    void parseRejectsCountMismatchAndBadJson()
    {
        assertThrows(EmbeddingClient.EmbeddingException.class, () -> EmbeddingClient.parse("{\"data\":[]}", 1, 4));
        assertThrows(EmbeddingClient.EmbeddingException.class, () -> EmbeddingClient.parse("not json", 1, 4));
        assertThrows(EmbeddingClient.EmbeddingException.class, () -> EmbeddingClient.parse(
                "{\"data\":[{\"index\":0,\"embedding\":[1,0,0,0]},{\"index\":0,\"embedding\":[0,1,0,0]}]}", 2, 4));
    }
}
