package com.lxq.cloud.module.ai.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.ai.retry.NonTransientAiException;
import org.springframework.ai.tool.ToolCallback;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.AssistantMessage;

/** Stateless Responses tool loop for models that reject tools on Chat Completions. */
final class ResponsesToolClient
{
    private static final ObjectMapper JSON = new ObjectMapper();
    private final AiUsageRecorder recorder;
    private final HttpClient http;
    private final URI endpoint;
    private final String key;
    private final String model;
    private final int tokenLimit;

    ResponsesToolClient(HttpClient http, String base, String key, String model, Integer tokenLimit, AiUsageRecorder recorder)
    {
        this.http = http;
        this.recorder = recorder;
        this.endpoint = URI.create(base + "/v1/responses");
        this.key = key;
        this.model = model;
        this.tokenLimit = tokenLimit == null ? 8192 : tokenLimit;
    }

    String reply(String system, String user, List<ToolCallback> callbacks, List<Message> history)
    {
        try
        {
            return run(system, user, callbacks, history);
        }
        catch (InterruptedException e)
        {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("模型请求被中断", e);
        }
        catch (IOException e)
        {
            throw new IllegalStateException("模型通信失败", e);
        }
    }

    private String run(String system, String user, List<ToolCallback> callbacks, List<Message> history) throws IOException, InterruptedException
    {
        ObjectNode body = JSON.createObjectNode().put("model", model).put("instructions", system)
                .put("store", false).put("parallel_tool_calls", false).put("max_output_tokens", tokenLimit);
        body.putArray("include").add("reasoning.encrypted_content");
        var input = body.putArray("input");
        for (Message message : history)
        {
            input.addObject().put("role", message instanceof AssistantMessage ? "assistant" : "user")
                    .put("content", message.getText());
        }
        input.addObject().put("role", "user").put("content", user);
        var tools = body.putArray("tools");
        var allowed = new HashMap<String, ToolCallback>();
        for (var callback : callbacks)
        {
            var def = callback.getToolDefinition();
            if (allowed.putIfAbsent(def.name(), callback) != null) throw new IllegalArgumentException("工具名称重复");
            tools.addObject().put("type", "function").put("name", def.name()).put("description", def.description())
                    .put("strict", false).set("parameters", JSON.readTree(def.inputSchema()));
        }

        var seen = new HashSet<String>();
        while (true)
        {
            var request = HttpRequest.newBuilder(endpoint).timeout(Duration.ofSeconds(75))
                    .header("Authorization", "Bearer " + key).header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofByteArray(JSON.writeValueAsBytes(body))).build();
            var response = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
            // Never log upstream bodies, tool outputs, prompts or tokens.
            if (response.statusCode() != 200)
                throw new NonTransientAiException(response.statusCode() + " - Responses request failed");
            JsonNode result = JSON.readTree(response.body());
            recorder.responses(model, result.path("usage"));
            if (!"completed".equals(result.path("status").asText()) || !result.path("output").isArray())
                throw new IllegalStateException("模型未完成回复");
            var text = new StringBuilder();
            JsonNode call = null;
            for (var item : result.path("output"))
            {
                // Preserve reasoning and message items for this turn only, including encrypted reasoning.
                input.add(item);
                switch (item.path("type").asText())
                {
                    case "function_call" -> {
                        if (call != null) throw new IllegalStateException("不允许并行执行工具");
                        call = item;
                    }
                    case "message" -> {
                        for (var part : item.path("content"))
                        {
                            if ("output_text".equals(part.path("type").asText())) text.append(part.path("text").asText());
                            if ("refusal".equals(part.path("type").asText())) text.append(part.path("refusal").asText());
                        }
                    }
                }
            }
            if (call == null) return text.toString();
            var callback = allowed.get(call.path("name").asText());
            String id = call.path("call_id").asText();
            if (callback == null || id.isBlank() || !seen.add(id) || seen.size() > 16 || !call.path("arguments").isTextual())
                throw new IllegalStateException("无效或重复的工具请求");
            // Use the exact same permission checks, action confirmations and budgets as Chat Completions.
            String output = callback.call(call.path("arguments").asText());
            input.addObject().put("type", "function_call_output").put("call_id", id).put("output", output == null ? "" : output);
        }
    }
}
