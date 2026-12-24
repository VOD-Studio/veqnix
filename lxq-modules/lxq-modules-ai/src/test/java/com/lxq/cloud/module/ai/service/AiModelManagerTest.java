package com.lxq.cloud.module.ai.service;

import com.lxq.cloud.module.ai.entity.AiModelConfig;
import com.lxq.cloud.module.ai.mapper.AiModelConfigMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

class AiModelManagerTest
{
    private AiModelManager manager;

    @BeforeEach
    void setUp()
    {
        manager = spy(new AiModelManager(mock(AiModelConfigMapper.class)));
        doReturn(null).when(manager).activeRow(anyString());
        ReflectionTestUtils.setField(manager, "fallbackBaseUrl", "https://example.invalid");
        ReflectionTestUtils.setField(manager, "fallbackApiKey", "test-key");
        ReflectionTestUtils.setField(manager, "fallbackModel", "fallback");
        ReflectionTestUtils.setField(manager, "fallbackTemperature", 1.0);
        ReflectionTestUtils.setField(manager, "fallbackMaxTokens", 8192);
    }

    @Test
    void refreshReusesChatAndVisionClientsWhileSettingsAreUnchanged()
    {
        doAnswer(ignored -> model(1L, "chat")).when(manager).activeRow("chat");
        doAnswer(ignored -> model(2L, "vision")).when(manager).activeRow("vision");
        manager.refresh();
        OpenAiChatModel firstChat = manager.getCurrent();
        OpenAiChatModel firstVision = manager.getVision();

        // 120 unchanged database snapshots represent one hour of scheduled refreshes.
        for (int refresh = 0; refresh < 120; refresh++)
        {
            manager.scheduledRefresh();
        }

        verify(manager, times(2)).build(anyString(), anyString(), anyString(), any(), any(), any());
        assertSame(firstChat, manager.getCurrent());
        assertSame(firstVision, manager.getVision());
    }

    @Test
    void refreshRebuildsEditedSettingsAndKeepsLastWorkingClientOnFailure()
    {
        AiModelConfig chat = model(1L, "chat");
        doReturn(chat).when(manager).activeRow("chat");
        manager.refresh();
        OpenAiChatModel first = manager.getCurrent();

        chat.setApiKey("rotated-key");
        manager.refresh();
        OpenAiChatModel rotated = manager.getCurrent();
        assertNotSame(first, rotated);

        chat.setApiKey("invalid-key");
        doThrow(new IllegalArgumentException("bad config")).when(manager)
                .build(anyString(), eq("invalid-key"), anyString(), any(), any(), any());
        manager.refresh();
        assertSame(rotated, manager.getCurrent());
        assertEquals("chat", manager.getActiveModelCode());
    }

    @Test
    void refreshKeepsFallbackClientAndClearsDisabledVision()
    {
        doReturn(model(2L, "vision")).when(manager).activeRow("vision");
        OpenAiChatModel fallback = manager.getCurrent();
        manager.refresh();
        assertSame(fallback, manager.getCurrent());

        doReturn(null).when(manager).activeRow("vision");
        manager.refresh();
        assertNull(manager.getVision());
        assertEquals("", manager.getVisionSource());
        assertEquals("", manager.getVisionModelCode());
        assertSame(fallback, manager.getCurrent());
    }

    private static AiModelConfig model(long id, String code)
    {
        AiModelConfig row = new AiModelConfig();
        row.setId(id);
        row.setModelName(code);
        row.setModelCode(code);
        row.setBaseUrl("https://example.invalid");
        row.setApiKey("test-key");
        return row;
    }
}
