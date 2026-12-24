package com.lxq.cloud.module.im.config;

import com.lxq.cloud.module.im.realtime.ImRealtimePublisher;
import com.lxq.cloud.module.im.realtime.ImRedisSubscriber;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

/**
 * 即时聊天 Redis 订阅配置。
 *
 * @author lxq
 */
@Configuration
public class ImRedisRealtimeConfig
{
    @Bean(name = "imRedisMessageListenerContainer")
    public RedisMessageListenerContainer imRedisMessageListenerContainer(
            RedisConnectionFactory connectionFactory, ImRedisSubscriber subscriber)
    {
        RedisMessageListenerContainer container = new RedisMessageListenerContainer();
        container.setConnectionFactory(connectionFactory);
        container.addMessageListener(subscriber, new ChannelTopic(ImRealtimePublisher.CHANNEL));
        return container;
    }
}
