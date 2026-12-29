package com.lxq.cloud.module.ai.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.lxq.cloud.module.ai.mapper.AiUsageMapper;
import com.lxq.cloud.module.ai.mapper.AiUsageMapper.Entry;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.api.OpenAiApi;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.scheduler.Schedulers;

import java.math.BigDecimal;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.concurrent.atomic.AtomicReference;

@Service
public class AiUsageRecorder
{
    static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private final AiUsageMapper mapper;

    public AiUsageRecorder(AiUsageMapper mapper)
    {
        this.mapper = mapper;
    }

    static String provider(String base)
    {
        return switch (AiModelManager.normalizeBaseUrl(base).toLowerCase(java.util.Locale.ROOT))
        {
            case "https://api.openai.com" -> "OpenAI";
            case "https://api.deepseek.com" -> "DeepSeek";
            default -> "其他";
        };
    }

    // 标准档每百万 Token，以分/美分计。按调用时价格入账，历史不随配置重算。
    static BigDecimal estimate(String provider, String model, long input, long output, long cached, ZonedDateTime time)
    {
        long amount;
        if ("OpenAI".equals(provider) && "gpt-6.2-sol".equals(model))
        {
            amount = (input - cached) * 200 + cached * 10;
            amount = input > 272000 ? amount * 2 + output * 1500 : amount + output * 1000;
        }
        else if ("DeepSeek".equals(provider) && "deepseek-flash".equals(model))
        {
            int hour = time.getHour();
            boolean peak = time.getDayOfWeek().getValue() <= 5 && (hour >= 9 && hour < 12 || hour >= 14 && hour < 18);
            amount = ((input - cached) * 100 + cached * 2 + output * 400) * (peak ? 2 : 1);
        }
        else return null;
        return BigDecimal.valueOf(amount, 8);
    }

    private void save(String provider, String model, long input, long output, long cached, long tokens)
    {
        if (tokens <= 0 || input < 0 || output < 0 || input + output <= 0) return;
        cached = Math.max(0, Math.min(input, cached));
        ZonedDateTime now = ZonedDateTime.now(ZONE);
        try
        {
            mapper.add(new Entry(now.toLocalDate(), provider, model, 1, input, output, cached, tokens,
                    estimate(provider, model, input, output, cached, now)));
        }
        catch (RuntimeException e)
        {
            LoggerFactory.getLogger(getClass()).warn("模型用量保存失败，已保留正常回复 ({})", e.getClass().getSimpleName());
        }
    }

    void responses(String model, JsonNode usage)
    {
        save("OpenAI", model, usage.path("input_tokens").asInt(), usage.path("output_tokens").asInt(),
                usage.path("input_tokens_details").path("cached_tokens").asInt(), usage.path("total_tokens").asInt());
    }

    private void record(String provider, String model, Usage usage)
    {
        if (usage == null || usage.getPromptTokens() == null || usage.getCompletionTokens() == null) return;
        Integer cached = usage.getNativeUsage() instanceof OpenAiApi.Usage raw && raw.promptTokensDetails() != null
                ? raw.promptTokensDetails().cachedTokens() : null;
        save(provider, model, usage.getPromptTokens(), usage.getCompletionTokens(), cached == null ? 0 : cached,
                usage.getTotalTokens() == null ? (long) usage.getPromptTokens() + usage.getCompletionTokens() : usage.getTotalTokens());
    }

    // 在模型快照上绑定来源，切换配置不会改变正在生成的回复归属。工具轮由 Spring AI 返回累计用量。
    ChatModel wrap(ChatModel delegate, String base, String model)
    {
        String provider = provider(base);
        return new ChatModel()
        {
            @Override
            public ChatOptions getDefaultOptions() { return delegate.getDefaultOptions(); }

            @Override
            public ChatResponse call(Prompt prompt)
            {
                ChatResponse response = delegate.call(prompt);
                if (response != null) record(provider, model, response.getMetadata().getUsage());
                return response;
            }

            @Override
            public Flux<ChatResponse> stream(Prompt prompt)
            {
                return Flux.defer(() -> {
                    AtomicReference<Usage> last = new AtomicReference<>();
                    return delegate.stream(prompt).doOnNext(response -> {
                        Usage usage = response.getMetadata().getUsage();
                        if (usage != null && usage.getTotalTokens() != null && usage.getTotalTokens() > 0) last.set(usage);
                    }).doFinally(signal -> {
                        Usage usage = last.get();
                        if (usage != null) Schedulers.boundedElastic().schedule(() -> record(provider, model, usage));
                    });
                });
            }
        };
    }
}
