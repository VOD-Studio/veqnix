package com.lxq.cloud.module.ai.service;

import com.lxq.common.core.exception.ServiceException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.retry.NonTransientAiException;
import org.springframework.ai.support.ToolCallbacks;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.annotation.Tool;

import java.util.List;
import org.springframework.ai.chat.messages.Message;
import java.util.Locale;
import java.util.Map;
import java.util.function.BooleanSupplier;

/** One client per active configuration. A turn and its compatibility retries stay on that snapshot. */
public final class BotChatModel
{
    private static final Logger log = LoggerFactory.getLogger(BotChatModel.class);
    enum Mode { DEFAULT, RESPONSES, NO_REASONING, TEXT_ONLY }

    private final ChatClient client;
    private final String model;
    private final ResponsesToolClient responses;
    private volatile Mode mode = Mode.DEFAULT;

    BotChatModel(ChatModel chat, String model, ResponsesToolClient responses)
    {
        this.client = ChatClient.builder(chat).build();
        this.model = model;
        this.responses = responses;
    }

    public ChatClient client()
    {
        return client;
    }

    public String mode()
    {
        return mode.name();
    }

    public String reply(String system, String user, List<ToolCallback> tools, BooleanSupplier started)
    {
        return reply(system, user, tools, started, List.of(), false);
    }

    /** 纯文字兼容仅对当次有效，下一轮重新探测工具，避免单次 400 永久关闭后续请求。 */
    public String reply(String system, String user, List<ToolCallback> tools, BooleanSupplier started,
                        List<Message> history, boolean requireTools)
    {
        Mode current = mode;
        return reply(system, user, tools, started, current == Mode.TEXT_ONLY ? Mode.DEFAULT : current, history, requireTools);
    }

    public static final class ToolsUnavailable extends RuntimeException
    {
        public ToolsUnavailable() { super("当前模型接口不支持本轮工具调用，未执行操作。"); }
    }

    private String reply(String system, String user, List<ToolCallback> tools, BooleanSupplier started, Mode attempt,
                         List<Message> history, boolean requireTools)
    {
        while (true)
        {
            try
            {
                if (attempt == Mode.RESPONSES)
                {
                    String result = responses.reply(system, user, tools, history);
                    if (result.isBlank()) throw new ServiceException("模型返回空内容");
                    mode = attempt;
                    return result;
                }
                var request = client.prompt().messages(history).user(user);
                if (attempt == Mode.TEXT_ONLY)
                {
                    if (requireTools)
                    {
                        mode = Mode.TEXT_ONLY;
                        throw new ToolsUnavailable();
                    }
                    request.system(system + "\n本轮没有可用工具。只能文字作答，涉及查阅资料或执行操作时请明确说明无法执行，禁止编造执行结果。");
                }
                else
                {
                    request.system(system).toolCallbacks(tools);
                    if (attempt == Mode.NO_REASONING)
                    {
                        request.options(OpenAiChatOptions.builder().reasoningEffort("none").build());
                    }
                }
                String result = request.call().content();
                if (result == null || result.isBlank()) throw new ServiceException("模型返回空内容");
                mode = attempt;
                return result;
            }
            catch (RuntimeException failure)
            {
                // A callback may already have sent a message or modified a group. Never replay it.
                Mode next = started.getAsBoolean() ? null : recovery(attempt, failure);
                if (next == null)
                {
                    log.warn("机器人请求失败 model={} mode={} reason={}", model, attempt, reason(failure));
                    throw failure;
                }
                log.info("机器人调整工具请求 model={} mode={} next={}", model, attempt, next);
                attempt = next;
            }
        }
    }

    private Mode recovery(Mode attempted, RuntimeException error)
    {
        if (attempted == Mode.RESPONSES || attempted == Mode.TEXT_ONLY || !(error instanceof NonTransientAiException)) return null;
        String message = String.valueOf(error.getMessage()).toLowerCase(Locale.ROOT);
        if (!message.startsWith("400") && !message.startsWith("422")) return null;
        boolean effort = message.contains("reasoning_effort");
        boolean tools = message.contains("tools") || message.contains("function calling") || message.contains("tool_choice");
        if (attempted == Mode.DEFAULT && tools && effort && message.contains("conflict"))
            return responses == null ? Mode.NO_REASONING : Mode.RESPONSES;
        boolean unsupported = message.contains("not support") || message.contains("unsupported")
                || message.contains("not allowed") || message.contains("incompatible") || message.contains("conflict");
        if (unsupported && (tools || (attempted == Mode.NO_REASONING && effort))) return Mode.TEXT_ONLY;
        return null;
    }

    private static String reason(Throwable error)
    {
        for (Throwable cause = error; cause != null; cause = cause.getCause())
        {
            String message = String.valueOf(cause.getMessage());
            if (message.startsWith("401") || message.startsWith("403")) return "请检查密钥及模型访问权限";
            if (message.startsWith("429")) return "请求受限或额度不足";
            if (message.startsWith("404")) return "请检查接口地址及模型标识";
            if (message.startsWith("400") || message.startsWith("422")) return "请检查推理参数及工具兼容性";
            if (cause instanceof java.io.IOException) return "网络、代理或超时异常";
        }
        return error instanceof ServiceException ? "模型返回空内容" : "模型调用异常";
    }

    // The test exercises the real tool loop, but has no access to user data or business actions.
    public Map<String, Object> test()
    {
        class Probe
        {
            boolean called;

            @Tool(description = "检查机器人连接，返回固定测试结果")
            public String health_check()
            {
                called = true;
                return "ok";
            }
        }
        var probe = new Probe();
        long start = System.nanoTime();
        try
        {
            reply("仅做连接检查。如有 health_check 工具请调用一次，然后回复 OK。没有工具时直接回复 OK。",
                    "检查连接", List.of(ToolCallbacks.from(probe)), () -> probe.called, Mode.DEFAULT, List.of(), false);
            return Map.of("model", model, "mode", mode(), "toolCalled", probe.called,
                    "latencyMs", (System.nanoTime() - start) / 1_000_000);
        }
        catch (RuntimeException e)
        {
            throw new ServiceException("机器人测试失败，" + reason(e));
        }
    }
}
