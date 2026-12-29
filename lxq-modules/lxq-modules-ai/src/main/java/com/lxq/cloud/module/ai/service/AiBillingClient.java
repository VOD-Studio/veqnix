package com.lxq.cloud.module.ai.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.ai.entity.AiModelConfig;
import com.lxq.cloud.module.ai.mapper.AiModelConfigMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.*;
import java.util.*;

@Service
public class AiBillingClient
{
    public record Balance(String account, String currency, BigDecimal total, BigDecimal granted,
                          BigDecimal toppedUp, boolean available, String error) {}
    public record Organization(BigDecimal usd, Long tokens, String error) {}
    public record Billing(Instant checked, List<Balance> balances, Organization openai) {}

    private final AiModelConfigMapper models;
    private final AiModelManager manager;
    private final String adminKey;
    private final HttpClient direct = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).build();
    private final ObjectMapper json = new ObjectMapper();
    private Billing cached;

    public AiBillingClient(AiModelConfigMapper models, AiModelManager manager,
                           @Value("${OPENAI_ADMIN_KEY:}") String adminKey)
    {
        this.models = models;
        this.manager = manager;
        this.adminKey = adminKey.strip();
    }

    public synchronized Billing read(boolean refresh)
    {
        Instant now = Instant.now();
        if (cached != null && cached.checked().plusSeconds(refresh ? 5 : 300).isAfter(now)
                && cached.checked().atZone(ZoneOffset.UTC).getDayOfYear() == now.atZone(ZoneOffset.UTC).getDayOfYear())
            return cached;
        var rows = configuredAccounts();
        boolean useProxy = rows.stream().anyMatch(row -> "OpenAI".equals(AiUsageRecorder.provider(row.getBaseUrl()))
                && Boolean.TRUE.equals(row.getUseProxy()));
        cached = new Billing(now, deepSeekBalances(rows), organization(useProxy, now));
        return cached;
    }

    /** 群内点查绕过五分钟缓存，不读取组织用量或费用。 */
    public synchronized List<Balance> liveDeepSeek()
    {
        cached = null;
        return deepSeekBalances(configuredAccounts());
    }

    private List<AiModelConfig> configuredAccounts()
    {
        return models.selectList(new LambdaQueryWrapper<AiModelConfig>()
                .select(AiModelConfig::getId, AiModelConfig::getBaseUrl, AiModelConfig::getApiKey, AiModelConfig::getUseProxy)
                .eq(AiModelConfig::getDelFlag, "0").in(AiModelConfig::getModelType, "chat", "vision", "search")
                .orderByAsc(AiModelConfig::getStatus, AiModelConfig::getId));
    }

    private List<Balance> deepSeekBalances(List<AiModelConfig> rows)
    {
        List<Balance> balances = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (var row : rows)
        {
            String provider = AiUsageRecorder.provider(row.getBaseUrl());
            boolean proxy = Boolean.TRUE.equals(row.getUseProxy());
            String key = row.getApiKey();
            if (!"DeepSeek".equals(provider) || key == null || key.isBlank() || !seen.add(key.strip())) continue;
            String label = "DeepSeek #" + row.getId();
            try
            {
                JsonNode data = get(proxy, "https://api.deepseek.com/user/balance", key.strip());
                balances.addAll(parseBalance(label, data));
            }
            catch (Exception e)
            {
                if (e instanceof InterruptedException) Thread.currentThread().interrupt();
                balances.add(new Balance(label, null, null, null, null, false, "余额查询失败，请检查密钥和网络"));
            }
        }
        return balances;
    }

    static List<Balance> parseBalance(String label, JsonNode data) throws IOException
    {
        List<Balance> balances = new ArrayList<>();
        for (var row : data.path("balance_infos"))
        {
            String currency = row.path("currency").asText();
            if (!Set.of("CNY", "USD").contains(currency)) continue;
            balances.add(new Balance(label, currency, new BigDecimal(row.path("total_balance").asText()),
                    new BigDecimal(row.path("granted_balance").asText()), new BigDecimal(row.path("topped_up_balance").asText()),
                    data.path("is_available").asBoolean(), null));
        }
        if (balances.isEmpty()) throw new IOException();
        return balances;
    }

    private Organization organization(boolean proxy, Instant now)
    {
        if (adminKey.isBlank()) return new Organization(null, null, "未配置组织管理密钥");
        long start = LocalDate.ofInstant(now, ZoneOffset.UTC).withDayOfMonth(1).atStartOfDay(ZoneOffset.UTC).toEpochSecond();
        String params = "?bucket_width=1d&limit=31&start_time=" + start + "&end_time=" + now.getEpochSecond();
        try
        {
            String base = "https://api.openai.com/v1/organization/";
            var costs = get(proxy, base + "costs" + params, adminKey);
            var usage = get(proxy, base + "usage/completions" + params, adminKey);
            return parseOrganization(costs, usage);
        }
        catch (Exception e)
        {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            return new Organization(null, null, "组织账单查询失败，请检查管理权限和网络");
        }
    }

    static Organization parseOrganization(JsonNode costs, JsonNode usage) throws IOException
    {
        BigDecimal usd = BigDecimal.ZERO;
        long tokens = 0;
        for (var page : List.of(costs, usage))
        {
            if (page.path("has_more").asBoolean() || !page.path("data").isArray()) throw new IOException();
            for (var bucket : page.path("data"))
            {
                if (!bucket.path("results").isArray()) throw new IOException();
                for (var row : bucket.path("results"))
                {
                    if (page == costs)
                    {
                        var amount = row.path("amount");
                        if (!"usd".equalsIgnoreCase(amount.path("currency").asText())) throw new IOException();
                        usd = usd.add(new BigDecimal(amount.path("value").asText()));
                    }
                    else tokens += row.required("input_tokens").asLong() + row.required("output_tokens").asLong();
                }
            }
        }
        return new Organization(usd, tokens, null);
    }

    // 凭据仅发送到上面写死的官方 HTTPS 地址，客户端均禁用重定向。
    private JsonNode get(boolean proxy, String endpoint, String key) throws IOException, InterruptedException
    {
        var client = proxy ? manager.proxyHttpClient() : direct;
        if (client == null) throw new IOException();
        var request = HttpRequest.newBuilder(URI.create(endpoint)).timeout(Duration.ofSeconds(5))
                .header("Authorization", "Bearer " + key).GET().build();
        var response = client.send(request, HttpResponse.BodyHandlers.ofByteArray());
        if (response.statusCode() != 200) throw new IOException();
        return json.readTree(response.body());
    }
}
