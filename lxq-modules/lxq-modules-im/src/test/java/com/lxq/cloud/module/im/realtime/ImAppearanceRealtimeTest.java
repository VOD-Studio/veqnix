package com.lxq.cloud.module.im.realtime;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.im.event.ImAppearanceChangedEvent;
import com.lxq.cloud.module.im.event.ImUnreadChanged;
import com.lxq.cloud.module.im.group.service.ImGroupPinService;
import com.lxq.cloud.module.im.mapper.ImMessageMapper;
import com.lxq.cloud.module.im.websocket.ImSessionRegistry;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Map;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ImAppearanceRealtimeTest
{
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final ImRealtimePublisher publisher = new ImRealtimePublisher(redis, objectMapper);
    private final ImSessionRegistry sessions = mock(ImSessionRegistry.class);
    private final ImUnreadSignals signals = new ImUnreadSignals();
    private final ImRedisSubscriber subscriber = new ImRedisSubscriber(
            objectMapper, sessions, mock(ImMessageMapper.class), publisher, signals);

    @Configuration(proxyBeanMethods = false)
    @EnableTransactionManagement
    static class Transactions
    {
    }

    @Test
    void onlyCommittedUnreadChangesWakeTheMatchingDevice() throws SQLException
    {
        Runnable owner = mock(Runnable.class);
        Runnable other = mock(Runnable.class);
        signals.subscribe(70L, "one", owner);
        signals.subscribe(71L, "two", other);
        try (var context = transactionContext())
        {
            var transactions = new TransactionTemplate(context.getBean(DataSourceTransactionManager.class));
            transactions.executeWithoutResult(status -> {
                context.publishEvent(new ImUnreadChanged(71L));
                status.setRollbackOnly();
            });
            transactions.executeWithoutResult(status -> {
                context.publishEvent(new ImUnreadChanged(70L));
                verifyNoInteractions(redis);
            });
        }
        deliverPublishedEvent();
        verify(owner).run();
        verifyNoInteractions(other, sessions);
    }

    @Test
    void broadcastsOnlyTheChangedKeyAfterCommit() throws SQLException
    {
        try (var context = transactionContext())
        {
            var transactions = new TransactionTemplate(context.getBean(DataSourceTransactionManager.class));
            transactions.executeWithoutResult(status ->
            {
                context.publishEvent(ImAppearanceChangedEvent.forUser(9_007_199_254_740_993L));
                verifyNoInteractions(redis);
            });
        }

        deliverPublishedEvent();
        verify(sessions).broadcast("appearance_changed", Map.of("userId", "9007199254740993"));
    }

    @Test
    void suppressesNotificationWhenTheWriteRollsBack() throws SQLException
    {
        try (var context = transactionContext())
        {
            var transactions = new TransactionTemplate(context.getBean(DataSourceTransactionManager.class));
            transactions.executeWithoutResult(status ->
            {
                context.publishEvent(ImAppearanceChangedEvent.forCatalog());
                status.setRollbackOnly();
            });
        }
        verifyNoInteractions(redis, sessions);
    }

    @Test
    void broadcastsCatalogInvalidationWithoutDisclosingAnyTitleData()
    {
        publisher.publishAppearanceChanged(ImAppearanceChangedEvent.forCatalog());
        deliverPublishedEvent();
        verify(sessions).broadcast("appearance_changed", Map.of("catalog", true));
    }

    @Test
    void serializesProfileInvalidationInTheSameIdOnlyEnvelope()
    {
        publisher.publishProfileChanged(42L);
        deliverPublishedEvent();
        verify(sessions).broadcast("profile_changed", Map.of("userId", "42"));
    }

    private AnnotationConfigApplicationContext transactionContext() throws SQLException
    {
        var dataSource = mock(DataSource.class);
        when(dataSource.getConnection()).thenReturn(mock(Connection.class));

        var context = new AnnotationConfigApplicationContext();
        context.register(Transactions.class, ImMessageEventListener.class);
        context.registerBean(DataSourceTransactionManager.class, () -> new DataSourceTransactionManager(dataSource));
        context.registerBean(ImGroupPinService.class, () -> mock(ImGroupPinService.class));
        context.registerBean(ImRealtimePublisher.class, () -> publisher);
        context.refresh();
        return context;
    }

    private void deliverPublishedEvent()
    {
        var payload = ArgumentCaptor.forClass(String.class);
        verify(redis).convertAndSend(eq(ImRealtimePublisher.CHANNEL), payload.capture());
        var message = mock(Message.class);
        when(message.getBody()).thenReturn(payload.getValue().getBytes(StandardCharsets.UTF_8));
        subscriber.onMessage(message, new byte[0]);
    }
}
