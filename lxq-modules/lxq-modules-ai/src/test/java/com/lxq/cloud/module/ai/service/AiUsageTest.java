package com.lxq.cloud.module.ai.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.ai.mapper.AiUsageMapper;
import com.lxq.cloud.module.ai.mapper.AiUsageMapper.Entry;
import com.lxq.cloud.module.ai.mapper.AiUsageMapper.Limits;
import com.lxq.common.core.exception.ServiceException;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.api.OpenAiApi;
import reactor.core.publisher.Flux;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.*;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AiUsageTest
{
    private final AiUsageMapper mapper = mock(AiUsageMapper.class);
    private final AiBillingClient client = mock(AiBillingClient.class);
    private final AiUsageService service = new AiUsageService(mapper, client);
    private final ObjectMapper json = new ObjectMapper();

    @Test
    void onlyRecognizesOfficialHostsAndKnownPrices()
    {
        assertEquals("其他", AiUsageRecorder.provider("https://api.deepseek.com.fake/v1"));
        assertEquals("其他", AiUsageRecorder.provider("http://api.openai.com"));
        assertEquals("DeepSeek", AiUsageRecorder.provider("https://api.deepseek.com/v1/"));
        var peak = ZonedDateTime.parse("2026-12-29T10:00:00+08:00[Asia/Shanghai]");
        assertEquals("2.00000000", AiUsageRecorder.estimate("DeepSeek", "deepseek-flash", 1000000, 0, 0, peak).toPlainString());
        assertEquals("0.02000000", AiUsageRecorder.estimate("DeepSeek", "deepseek-flash", 1000000, 0, 1000000, peak.plusHours(10)).toPlainString());
        assertEquals("0.00031000", AiUsageRecorder.estimate("OpenAI", "gpt-6.2-sol", 100, 30, 100, peak).toPlainString());
        assertNull(AiUsageRecorder.estimate("其他", "gpt-6.2-sol", 100, 30, 100, peak));
    }

    @Test
    void streamCountsLastUsageOnceAndMapperFailureDoesNotBreakChat()
    {
        var raw = new OpenAiApi.Usage(30, 100, 130, new OpenAiApi.Usage.PromptTokensDetails(0, 10), null);
        var usage = new DefaultUsage(100, 30, 130, raw);
        var response = new ChatResponse(List.of(), ChatResponseMetadata.builder().usage(usage).build());
        var model = mock(ChatModel.class);
        var prompt = new Prompt("hello");
        when(model.stream(prompt)).thenReturn(Flux.just(response, response, new ChatResponse(List.of())));
        when(model.call(prompt)).thenReturn(response);
        var metered = new AiUsageRecorder(mapper).wrap(model, "https://api.openai.com/v1", "gpt-6.2-sol");
        assertEquals(3, metered.stream(prompt).collectList().block().size());
        verify(mapper, timeout(2000)).add(argThat(e -> e.tokens() == 130 && e.cached() == 10 && e.calls() == 1));
        doThrow(new IllegalStateException()).when(mapper).add(any());
        assertSame(response, metered.call(prompt));
        verify(mapper, times(2)).add(any());
    }

    @Test
    void balanceAndOrganizationAreDifferentAccountsAndIncompletePagesFailClosed() throws Exception
    {
        var data = json.readTree("""
            {"is_available":true,"balance_infos":[{"currency":"CNY","total_balance":"1.09","granted_balance":"0.00","topped_up_balance":"1.09"}]}
            """);
        var balances = AiBillingClient.parseBalance("DeepSeek #6", data);
        var costs = json.readTree("""
            {"data":[{"results":[{"amount":{"currency":"usd","value":0.32}}]}]}
            """);
        var usage = json.readTree("""
            {"data":[{"results":[{"input_tokens":37,"output_tokens":12}]}]}
            """);
        var org = AiBillingClient.parseOrganization(costs, usage);
        assertEquals(new BigDecimal("0.32"), org.usd());
        assertEquals(49L, org.tokens());
        assertThrows(IOException.class, () -> AiBillingClient.parseOrganization(costs, json.readTree("{\"has_more\":true}")));
        var now = LocalDate.now(AiUsageRecorder.ZONE);
        when(client.read(false)).thenReturn(new AiBillingClient.Billing(Instant.now(), balances, org));
        when(mapper.limits()).thenReturn(new Limits(BigDecimal.TEN, BigDecimal.ZERO, BigDecimal.ONE));
        when(mapper.daily()).thenReturn(List.of(
                new Entry(now, "OpenAI", "gpt-6.2-sol", 1, 100, 20, 10, 120, BigDecimal.ONE),
                new Entry(now, "legacy", "历史未归属", 1, 0, 0, 0, 900, null)));
        assertEquals(2, service.report(false).alerts().size());
        String answer = service.answer("本月 GPT 用量和余额", true);
        assertTrue(answer.contains("120 Token") && answer.contains("0.32 USD"));
        assertFalse(answer.contains("900") || answer.contains("1.09"));
        assertTrue(service.answer("DeepSeek余额", true).contains("1.09 CNY"));
        assertTrue(service.answer("全站模型用量", true).contains("1020 Token"));
    }

    @Test
    void accessCheckPrecedesAllBillingCalls()
    {
        assertTrue(AiUsageService.matches("deepseek和GPT的用量或者剩余额度等信息"));
        assertTrue(AiUsageService.matches("这个月大模型花了多少钱"));
        assertFalse(AiUsageService.matches("帮我查一下个人资料"));
        assertFalse(AiUsageService.matches("我最近7天AI使用统计"));
        assertTrue(service.answer("gpt余额", false).contains("仅限"));
        assertThrows(ServiceException.class, () -> service.save(new Limits(BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("-1"))));
        verifyNoInteractions(mapper, client);
    }
}
