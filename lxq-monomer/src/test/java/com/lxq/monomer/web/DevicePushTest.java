package com.lxq.monomer.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.im.event.ImMessageCreatedEvent;
import com.lxq.cloud.module.im.group.event.ImGroupMessageCreatedEvent;
import com.lxq.cloud.module.im.group.vo.ImGroupMessageVO;
import com.lxq.cloud.module.im.service.ImConversationService;
import com.lxq.cloud.module.im.service.ImMessageContentValidator;
import com.lxq.cloud.module.im.vo.ImMessageVO;
import com.lxq.cloud.module.im.vo.ImUnreadVO;
import com.lxq.common.core.constant.CacheConstants;
import com.lxq.common.redis.service.RedisService;
import com.lxq.system.api.model.LoginUser;
import com.lxq.system.service.ISysPermissionService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.ZSetOperations;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class DevicePushTest
{
    private final String grant = "d".repeat(64);
    private final String instance = UUID.randomUUID().toString();
    private final String rid = "testregistration";
    private final String key = "a".repeat(24);
    private final StringRedisTemplate strings = mock(StringRedisTemplate.class);
    private final RedisService redis = mock(RedisService.class);
    private final ISysPermissionService permissions = mock(ISysPermissionService.class);
    private final ImConversationService messages = mock(ImConversationService.class);
    private final PortalPushClient client = mock(PortalPushClient.class);
    private final DevicePush push = new DevicePush(client, strings, redis, permissions, messages);
    private final ImUnreadVO unread = new ImUnreadVO(2, Map.of(8L, 1), Map.of(8L, 1));
    private final LoginUser login = new LoginUser();
    private final DevicePush.Chat direct = new DevicePush.Chat(70L, 8L, false);

    @SuppressWarnings("unchecked")
    DevicePushTest() throws Exception
    {
        when(client.key()).thenReturn(key);
        when(client.send(anyString(), anyString(), anyString())).thenReturn(true);
        ValueOperations<String, String> values = mock(ValueOperations.class);
        ZSetOperations<String, String> devices = mock(ZSetOperations.class);
        when(strings.opsForValue()).thenReturn(values);
        when(strings.opsForZSet()).thenReturn(devices);
        when(devices.reverseRange("im:push:devices:70", 0, 15)).thenReturn(Set.of(grant));
        when(values.get("im:push:target:" + grant)).thenReturn(rid + ":" + instance);
        when(values.get("im:push:registration:" + rid)).thenReturn(grant);
        when(values.get("im:device:key:" + grant)).thenReturn("s1");
        when(values.get("im:device:session:s1")).thenReturn(grant);
        when(values.setIfAbsent(anyString(), eq("1"), eq(Duration.ofMinutes(5)))).thenReturn(true, false);
        login.setUserid(70L);
        login.setToken("s1");
        when(redis.getCacheObject(CacheConstants.LOGIN_TOKEN_KEY + "s1")).thenReturn(login);
        when(permissions.loadLoginPermissions(login)).thenReturn(true);
        when(messages.deviceUnread(70L)).thenReturn(unread);
        when(messages.mutedGroupMention(70L, 8L)).thenReturn(null);
    }

    @AfterEach void close() { push.close(); }

    @Test void subscriptionChecksApplicationAndDeviceIdentity()
    {
        Duration ttl = Duration.ofHours(1);
        assertThat(push.bind(70L, grant, new DevicePush.Registration("other", rid, instance), ttl)).isFalse();
        assertThat(push.bind(70L, grant, new DevicePush.Registration(key, "bad:rid", instance), ttl)).isFalse();
        assertThat(push.bind(70L, grant, new DevicePush.Registration(key, rid, instance), ttl)).isTrue();
        verify(strings.opsForValue()).set("im:push:registration:" + rid, grant, ttl);
        push.remove(70L, grant);
        verify(strings).execute(org.mockito.ArgumentMatchers.<org.springframework.data.redis.core.script.RedisScript<Long>>any(),
                eq(List.of("im:push:target:" + grant, "im:push:registration:" + rid, "im:push:ack:" + grant,
                        "im:push:devices:70")), eq(rid + ":" + instance), eq(grant));
    }

    @Test void acknowledgedOrSeenMessagesDoNotSend() throws Exception
    {
        String cursor = ImDeviceController.revision(ImDeviceController.counts(unread));
        when(strings.opsForValue().get("im:push:ack:" + grant)).thenReturn(cursor);
        push.deliver(direct, 44L);
        when(messages.deviceUnread(70L)).thenReturn(new ImUnreadVO(0, Map.of(), Map.of()));
        push.deliver(direct, 45L);
        verify(client, never()).send(anyString(), anyString(), anyString());
    }

    @Test void expiredSwitchedAndUnboundSessionsDoNotSend() throws Exception
    {
        login.setUserid(71L);
        push.deliver(direct, 44L);
        login.setUserid(70L);
        when(redis.getCacheObject(CacheConstants.LOGIN_TOKEN_KEY + "s1")).thenReturn(null);
        push.deliver(direct, 45L);
        when(redis.getCacheObject(CacheConstants.LOGIN_TOKEN_KEY + "s1")).thenReturn(login);
        when(strings.opsForValue().get("im:push:registration:" + rid)).thenReturn("other");
        push.deliver(direct, 46L);
        verify(client, never()).send(anyString(), anyString(), anyString());
    }

    @Test void duplicatedEventsSendOnce() throws Exception
    {
        push.deliver(direct, 44L);
        push.deliver(direct, 44L);
        verify(client).send(rid, instance, "8");
    }

    @Test void mutedGroupPushesEachMentionOnlyOnce() throws Exception
    {
        when(messages.mutedGroupMention(70L, 8L)).thenReturn(40L);
        when(strings.opsForValue().setIfAbsent(anyString(), eq("1"), eq(Duration.ofDays(1)))).thenReturn(true, false);
        var group = new DevicePush.Chat(70L, 8L, true);
        push.deliver(group, 40L);
        // 之后的普通消息仍对应同一条 @我
        push.deliver(group, 41L);
        verify(strings.opsForValue(), times(2)).setIfAbsent("im:push:once:" + grant + ":g8:40", "1", Duration.ofDays(1));
        verify(client).send(rid, instance, "g8");
    }

    @Test void committedGroupMessageSkipsSenderAndRevokedEvents() throws Exception
    {
        var revoked = new ImMessageVO();
        revoked.setReceiverId(70L);
        revoked.setMsgId(99L);
        revoked.setConversationId(8L);
        revoked.setMsgType(1);
        push.direct(new ImMessageCreatedEvent(revoked));
        revoked.setMsgType(ImMessageContentValidator.REVOKED_MESSAGE_TYPE);
        push.direct(new ImMessageCreatedEvent(revoked));
        var group = new ImGroupMessageVO();
        group.setMsgId(99L);
        group.setGroupId(8L);
        group.setSenderId(71L);
        group.setMsgType(1);
        push.group(new ImGroupMessageCreatedEvent(group, List.of(71L, 70L)));
        verify(client, timeout(7000)).send(rid, instance, "g8");
        verify(strings.opsForZSet(), never()).reverseRange("im:push:devices:71", 0, 15);
        verify(client, never()).send(rid, instance, "8");
    }

    @Test void payloadIsSingleDeviceAndContainsNoCredentials() throws Exception
    {
        var json = new ObjectMapper();
        var api = new PortalPushClient(json, "", "", "com.lxq.yunmenhu.debug");
        assertThat(api.send(rid, instance, "g8")).isFalse();
        var payload = json.readTree(api.payload(rid, instance, "g8"));
        assertThat(payload.at("/audience/registration_id/0").asText()).isEqualTo(rid);
        assertThat(payload.at("/notification/android/intent/url").asText()).contains("com.lxq.yunmenhu.debug.OPEN_PUSH");
        assertThat(payload.at("/notification/android/extras/chat").asText()).isEqualTo("g8");
        assertThat(payload.at("/notification/android/alert").asText()).isEqualTo("你有新的聊天消息");
        assertThat(payload.toString()).doesNotContain(grant, "Authorization", "masterSecret", "senderId");
    }
}
