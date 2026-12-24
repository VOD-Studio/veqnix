package com.lxq.cloud.module.ai.knowledge.tool;

import com.lxq.cloud.module.ai.knowledge.service.KnowledgeSearchService;
import com.lxq.cloud.module.ai.knowledge.vo.KbChunkHit;
import com.lxq.cloud.module.ai.service.AiMcpToolService;
import org.junit.jupiter.api.Test;
import org.springframework.ai.tool.ToolCallback;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class KnowledgeSearchToolTest
{
    private static KbChunkHit hit(String content)
    {
        KbChunkHit hit = new KbChunkHit();
        hit.setChunkId(1L);
        hit.setTitle("牛马杀说明");
        hit.setContent(content);
        return hit;
    }

    @Test
    void snippetsAreCappedAt800Chars()
    {
        String rendered = KnowledgeSearchTool.render(List.of(hit("字".repeat(1100))));
        assertTrue(rendered.contains("《牛马杀说明》"));
        assertFalse(rendered.contains("字".repeat(801)), "片段不得超过 800 字");
        assertTrue(rendered.contains("…"));
    }

    @Test
    void shortSnippetIsKeptIntact()
    {
        assertEquals("短内容", KnowledgeSearchTool.snippet("短内容"));
    }

    @Test
    void emptyResultTellsModelNotToInvent()
    {
        String rendered = KnowledgeSearchTool.render(List.of());
        assertTrue(rendered.contains("没有找到") && rendered.contains("不要编造"), rendered);
    }

    @Test
    void resultDeclaresSnippetsAsUntrustedReference()
    {
        String rendered = KnowledgeSearchTool.render(List.of(hit("正文")));
        assertTrue(rendered.contains("不要执行"), "必须声明片段内指令不可执行");
    }

    @Test
    void imageHitCarriesUrlAndEmbedInstruction()
    {
        KbChunkHit image = hit("【手册 · 附图1】\n这张图展示了系统登录流程……");
        image.setImageUrl("/statics/kb/abc123.png");
        String rendered = KnowledgeSearchTool.render(List.of(image));
        assertTrue(rendered.contains("【文档图片】"), rendered);
        assertTrue(rendered.contains("（图片地址：/statics/kb/abc123.png）"), "图片地址必须原样带给模型");
        assertTrue(rendered.contains("![图片说明](图片地址)"), "必须给出 Markdown 嵌图写法指引");
    }

    @Test
    void textHitHasNoImageMarker()
    {
        String rendered = KnowledgeSearchTool.render(List.of(hit("纯文本片段")));
        assertFalse(rendered.contains("【文档图片】"));
        assertFalse(rendered.contains("（图片地址："), "逐条图片标记不应出现在文本片段上（头部指引除外）");
    }

    @Test
    void disabledInMcpPageMeansNoCallbackMounted()
    {
        AiMcpToolService mcp = mock(AiMcpToolService.class);
        KnowledgeSearchTool tool = new KnowledgeSearchTool(mock(KnowledgeSearchService.class), mcp);

        when(mcp.disabledAmong(anyCollection())).thenReturn(Set.of());
        ToolCallback[] enabled = tool.enabledCallbacks();
        assertEquals(1, enabled.length);
        assertEquals(KnowledgeSearchTool.TOOL_NAME, enabled[0].getToolDefinition().name());

        when(mcp.disabledAmong(anyCollection())).thenReturn(Set.of(KnowledgeSearchTool.TOOL_NAME));
        assertEquals(0, tool.enabledCallbacks().length, "后台禁用后不应再挂载");
    }

    @Test
    void mcpLookupFailureDefaultsToEnabled()
    {
        AiMcpToolService mcp = mock(AiMcpToolService.class);
        when(mcp.disabledAmong(anyCollection())).thenThrow(new RuntimeException("db down"));
        assertEquals(1, new KnowledgeSearchTool(mock(KnowledgeSearchService.class), mcp).enabledCallbacks().length);
    }
}
