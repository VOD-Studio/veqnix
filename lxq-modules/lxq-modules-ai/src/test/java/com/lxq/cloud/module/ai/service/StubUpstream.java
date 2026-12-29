package com.lxq.cloud.module.ai.service;

import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 测试用假上游：用 JDK HttpServer 同时充当「模型端点」和「出站代理」。
 * 经代理访问 http:// 端点时，JDK HttpClient 会把带绝对地址的请求原样转给代理，这里只记录、不转发。
 */
final class StubUpstream implements AutoCloseable
{
    private static final String COMPLETION = "{\"id\":\"chatcmpl-stub\",\"object\":\"chat.completion\",\"created\":1,"
            + "\"model\":\"stub\",\"choices\":[{\"index\":0,\"message\":{\"role\":\"assistant\",\"content\":\"连接成功\"},"
            + "\"finish_reason\":\"stop\"}],\"usage\":{\"prompt_tokens\":1,\"completion_tokens\":2,\"total_tokens\":3}}";

    private static final String STREAM = ""
            + "data: {\"id\":\"chatcmpl-stub\",\"object\":\"chat.completion.chunk\",\"created\":1,\"model\":\"stub\","
            + "\"choices\":[{\"index\":0,\"delta\":{\"role\":\"assistant\",\"content\":\"连接\"},\"finish_reason\":null}]}\n\n"
            + "data: {\"id\":\"chatcmpl-stub\",\"object\":\"chat.completion.chunk\",\"created\":1,\"model\":\"stub\","
            + "\"choices\":[{\"index\":0,\"delta\":{\"content\":\"成功\"},\"finish_reason\":\"stop\"}]}\n\n"
            + "data: {\"id\":\"chatcmpl-stub\",\"object\":\"chat.completion.chunk\",\"created\":1,\"model\":\"stub\","
            + "\"choices\":[],\"usage\":{\"prompt_tokens\":1,\"completion_tokens\":2,\"total_tokens\":3}}\n\n"
            + "data: [DONE]\n\n";

    private final HttpServer server;

    /** 请求行（方法 + 目标地址），按到达顺序 */
    final List<String> requestLines = Collections.synchronizedList(new ArrayList<>());

    /** 请求体，按到达顺序 */
    final List<String> bodies = Collections.synchronizedList(new ArrayList<>());

    /** Authorization 头，按到达顺序 */
    final List<String> authorizations = Collections.synchronizedList(new ArrayList<>());

    /** 向量接口返回的维度 */
    volatile int embeddingDimensions = 4;

    final java.util.Queue<String> replies = new java.util.concurrent.ConcurrentLinkedQueue<>();
    volatile int status = 200;
    final java.util.Queue<String> errors = new java.util.concurrent.ConcurrentLinkedQueue<>();

    StubUpstream() throws IOException
    {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange ->
        {
            requestLines.add(exchange.getRequestMethod() + " " + exchange.getRequestURI());
            authorizations.add(exchange.getRequestHeaders().getFirst("Authorization"));
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            bodies.add(body);
            byte[] bytes;
            String contentType;
            String error = errors.poll();
            int responseStatus = error == null ? status : 400;
            if (error != null)
            {
                bytes = ("{\"error\":{\"message\":\"" + error + "\"}}").getBytes(StandardCharsets.UTF_8);
                contentType = "application/json";
            }
            else if (!replies.isEmpty())
            {
                bytes = replies.remove().getBytes(StandardCharsets.UTF_8);
                contentType = "application/json";
            }
            else if (status != 200)
            {
                bytes = "{\"error\":{\"message\":\"boom\",\"type\":\"invalid_request_error\"}}".getBytes(StandardCharsets.UTF_8);
                contentType = "application/json";
            }
            else if (exchange.getRequestURI().getPath().endsWith("/v1/embeddings"))
            {
                // 按 input 条数造向量：第 i 条 = 单位向量（第 i%dim 维为 2，归一化后为 1）
                int dim = embeddingDimensions;
                int count = body.split("\"input\":\\[")[1].split("]")[0].split("\",\"", -1).length;
                StringBuilder data = new StringBuilder();
                for (int i = 0; i < count; i++)
                {
                    StringBuilder vec = new StringBuilder();
                    for (int d = 0; d < dim; d++)
                    {
                        vec.append(d > 0 ? "," : "").append(i % dim == d ? "2.0" : "0.0");
                    }
                    data.append(i > 0 ? "," : "").append("{\"index\":").append(i).append(",\"embedding\":[").append(vec).append("]}");
                }
                bytes = ("{\"data\":[" + data + "]}").getBytes(StandardCharsets.UTF_8);
                contentType = "application/json";
            }
            else if (body.contains("\"stream\":true"))
            {
                bytes = STREAM.getBytes(StandardCharsets.UTF_8);
                contentType = "text/event-stream";
            }
            else
            {
                bytes = COMPLETION.getBytes(StandardCharsets.UTF_8);
                contentType = "application/json";
            }
            exchange.getResponseHeaders().add("Content-Type", contentType);
            exchange.sendResponseHeaders(responseStatus, bytes.length);
            try (OutputStream out = exchange.getResponseBody())
            {
                out.write(bytes);
            }
        });
        server.start();
    }

    /** 直连时的端点前缀（不带 /v1） */
    String url()
    {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    String lastBody()
    {
        return bodies.get(bodies.size() - 1);
    }

    @Override
    public void close()
    {
        server.stop(0);
    }
}
