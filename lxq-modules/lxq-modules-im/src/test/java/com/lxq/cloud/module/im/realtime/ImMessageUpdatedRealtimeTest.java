package com.lxq.cloud.module.im.realtime;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.lxq.cloud.module.im.event.ImMessageUpdatedEvent;
import com.lxq.cloud.module.im.group.service.ImGroupPinService;
import com.lxq.cloud.module.im.group.vo.ImGroupMessageVO;
import com.lxq.cloud.module.im.mapper.ImMessageMapper;
import com.lxq.cloud.module.im.vo.ImMessageVO;
import com.lxq.cloud.module.im.websocket.ImSessionRegistry;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ImMessageUpdatedRealtimeTest
{
    private final ObjectMapper objectMapper = JsonMapper.builder().findAndAddModules().build();

    @Test
    void reactionUpdateReachesTheReceiverWithoutMarkingTheMessageDelivered()
    {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ImSessionRegistry sessions = mock(ImSessionRegistry.class);
        ImMessageMapper messages = mock(ImMessageMapper.class);
        ImUnreadSignals signals = new ImUnreadSignals();
        Runnable unread = mock(Runnable.class);
        signals.subscribe(2L, "device", unread);
        ImRealtimePublisher publisher = new ImRealtimePublisher(redis, objectMapper);
        ImMessageVO view = new ImMessageVO();
        view.setMsgId(44L);
        view.setSenderId(1L);
        view.setReceiverId(2L);
        view.setReactions(List.of(new ImGroupMessageVO.Reaction("👍", List.of("1"), null)));

        new ImMessageEventListener(publisher, mock(ImGroupPinService.class))
                .onMessageUpdated(new ImMessageUpdatedEvent(view, List.of(2L)));

        ArgumentCaptor<Object> body = ArgumentCaptor.forClass(Object.class);
        verify(redis).convertAndSend(eq(ImRealtimePublisher.CHANNEL), body.capture());
        assertThat(body.getValue().toString()).contains("\"type\":\"message_updated\"");
        Message message = mock(Message.class);
        when(message.getBody()).thenReturn(body.getValue().toString().getBytes(StandardCharsets.UTF_8));
        new ImRedisSubscriber(objectMapper, sessions, messages, publisher, signals).onMessage(message, null);

        verify(sessions).sendToUser(2L, "message_updated", view);
        verifyNoInteractions(messages, unread);
    }
}
