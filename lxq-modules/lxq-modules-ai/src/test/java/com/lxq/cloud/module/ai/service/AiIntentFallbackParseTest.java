package com.lxq.cloud.module.ai.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 意图兜底分类器的输出解析：模型可能带思考块/围栏/说明文字，解析必须稳 */
class AiIntentFallbackParseTest
{
    @Test
    void cleanJsonWriteWithRewrite()
    {
        AiIntentFallbackService.Result result = AiIntentFallbackService.parseResult(
                "{\"type\":\"WRITE\",\"rewrite\":\"把手机号修改为13800001234\"}");
        assertTrue(result.write());
        assertEquals("把手机号修改为13800001234", result.rewrite());
        assertFalse(result.failed());
    }

    @Test
    void cleanJsonDataRewriteNormalizedToNull()
    {
        AiIntentFallbackService.Result result = AiIntentFallbackService.parseResult(
                "{\"type\":\"DATA\",\"rewrite\":\"\"}");
        assertTrue(result.data());
        assertFalse(result.hasRewrite());
    }

    @Test
    void inlineThinkBlockIsStrippedBeforeParse()
    {
        AiIntentFallbackService.Result result = AiIntentFallbackService.parseResult(
                "<think>用户想改手机号，属于 WRITE，改写为规范句式…</think>{\"type\":\"WRITE\",\"rewrite\":\"把手机号修改为13800001234\"}");
        assertTrue(result.write());
        assertEquals("把手机号修改为13800001234", result.rewrite());
    }

    @Test
    void markdownFencedJsonIsParsed()
    {
        AiIntentFallbackService.Result result = AiIntentFallbackService.parseResult(
                "```json\n{\"type\":\"NONE\",\"rewrite\":\"\"}\n```");
        assertTrue(result.type().equals("NONE"));
        assertNull(result.rewrite());
    }

    @Test
    void junkTextFallsBackToTokenScan()
    {
        assertTrue(AiIntentFallbackService.parseResult("我认为这是 WRITE 意图").write());
        assertTrue(AiIntentFallbackService.parseResult("分类结果：DATA").data());
        assertEquals("NONE", AiIntentFallbackService.parseResult("今天天气不错").type());
    }

    @Test
    void updatesDoesNotMisleadDataToken()
    {
        // 词边界：UPDATE 里的 DATA 不算命中
        assertEquals("NONE", AiIntentFallbackService.parseResult("I will UPDATE the record").type());
    }

    @Test
    void unknownTypeFallsBackToTokenScan()
    {
        assertEquals("NONE",
                AiIntentFallbackService.parseResult("{\"type\":\"MAYBE\",\"rewrite\":\"\"}").type());
    }

    @Test
    void nullOrBlankIsUnavailable()
    {
        assertTrue(AiIntentFallbackService.parseResult(null).failed());
        assertTrue(AiIntentFallbackService.parseResult("   ").failed());
    }

    @Test
    void overlongRewriteIsTruncated()
    {
        String longRewrite = "把姓名更改为" + "张".repeat(600);
        AiIntentFallbackService.Result result = AiIntentFallbackService.parseResult(
                "{\"type\":\"WRITE\",\"rewrite\":\"" + longRewrite + "\"}");
        assertEquals(500, result.rewrite().length());
    }
}
