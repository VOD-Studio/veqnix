package com.lxq.monomer.web;

import com.lxq.cloud.module.im.event.ImMessageCreatedEvent;
import com.lxq.cloud.module.im.group.event.ImGroupMessageCreatedEvent;
import com.lxq.cloud.module.im.service.ImConversationService;
import com.lxq.cloud.module.im.vo.ImUnreadVO;
import com.lxq.common.core.constant.CacheConstants;
import com.lxq.common.redis.service.RedisService;
import com.lxq.system.api.model.LoginUser;
import com.lxq.system.service.ISysPermissionService;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static com.lxq.cloud.module.im.service.ImMessageContentValidator.*;

/** Delayed fallback for devices that did not acknowledge the current unread snapshot. */
@Component
public class DevicePush
{
    private static final Logger log = LoggerFactory.getLogger(DevicePush.class);
    private static final String TARGET = "im:push:target:";
    private static final String OWNER = "im:push:registration:";
    private static final String DEVICES = "im:push:devices:";
    private static final String ACK = "im:push:ack:";
    private static final DefaultRedisScript<Long> FORGET = new DefaultRedisScript<>("""
        if redis.call('GET', KEYS[1]) ~= ARGV[1] then return 0 end
        if redis.call('GET', KEYS[2]) == ARGV[2] then redis.call('DEL', KEYS[2]) end
        redis.call('DEL', KEYS[1], KEYS[3])
        return redis.call('ZREM', KEYS[4], ARGV[2])
        """, Long.class);
    private final PortalPushClient client;
    private final StringRedisTemplate strings;
    private final RedisService redis;
    private final ISysPermissionService permissions;
    private final ImConversationService conversations;
    DevicePush(PortalPushClient client, StringRedisTemplate strings, RedisService redis,
               ISysPermissionService permissions, ImConversationService conversations)
    {
        this.client = client;
        this.strings = strings;
        this.redis = redis;
        this.permissions = permissions;
        this.conversations = conversations;
    }

    private final ConcurrentHashMap<Chat, Long> pending = new ConcurrentHashMap<>();
    private final java.util.concurrent.ScheduledExecutorService workers = Executors.newScheduledThreadPool(3, task -> {
        Thread thread = new Thread(task, "im-offline-notify");
        thread.setDaemon(true);
        return thread;
    });

    public record Registration(String appKey, String rid, String instance) {}
    record Chat(long user, long id, boolean group) {
        String key() { return (group ? "g" : "") + id; }
    }

    String key() { return client.key(); }

    boolean bind(Long user, String grant, Registration registration, Duration ttl)
    {
        if (key().isEmpty() || !key().equals(registration.appKey()) || registration.rid() == null ||
                !registration.rid().matches("[A-Za-z0-9_-]{8,128}") || registration.instance() == null ||
                !registration.instance().matches("[a-f0-9]{8}(-[a-f0-9]{4}){3}-[a-f0-9]{12}")) return false;
        var values = strings.opsForValue();
        values.set(TARGET + grant, registration.rid() + ":" + registration.instance(), ttl);
        values.set(OWNER + registration.rid(), grant, ttl);
        var devices = strings.opsForZSet();
        String index = DEVICES + user;
        devices.add(index, grant, System.currentTimeMillis());
        devices.removeRange(index, 0, -17);
        strings.expire(index, Duration.ofMinutes(CacheConstants.APP_EXPIRATION));
        return true;
    }

    void remove(Long user, String grant)
    {
        String target = strings.opsForValue().get(TARGET + grant);
        if (target == null) return;
        // A phone may already have switched accounts. Never clear the next owner's registration.
        strings.execute(FORGET, List.of(TARGET + grant, OWNER + target.split(":", 2)[0],
                ACK + grant, DEVICES + user), target, grant);
    }

    void acknowledge(String grant, String cursor)
    {
        if (key().isEmpty() || !cursor.matches("[0-9a-f]{64}")) return;
        try {
            strings.opsForValue().set(ACK + grant, cursor, Duration.ofMinutes(2));
        } catch (RuntimeException ignored) {
            log.warn("备用推送确认暂不可用");
        }
    }

    @TransactionalEventListener
    public void direct(ImMessageCreatedEvent event)
    {
        var msg = event.message();
        if (event.notifyReceiver() && msg.getReceiverId() != null && msg.getConversationId() != null
                && !Objects.equals(msg.getSenderId(), msg.getReceiverId()))
            enqueue(new Chat(msg.getReceiverId(), msg.getConversationId(), false), msg.getMsgId(), msg.getMsgType());
    }

    @TransactionalEventListener
    public void group(ImGroupMessageCreatedEvent event)
    {
        var msg = event.message();
        if (key().isEmpty() || msg.getGroupId() == null ||
                (msg.isEdited() && !Objects.equals(msg.getMsgType(), REVOKED_MESSAGE_TYPE))) return;
        for (Long user : event.memberIds()) {
            if (user != null && !user.equals(msg.getSenderId()))
                enqueue(new Chat(user, msg.getGroupId(), true), msg.getMsgId(), msg.getMsgType());
        }
    }

    private void enqueue(Chat chat, Long message, Integer type)
    {
        if (key().isEmpty() || type == null || type == GROUP_NOTICE_MESSAGE_TYPE || message == null) return;
        if (type == REVOKED_MESSAGE_TYPE) {
            // Keep the scheduled slot so a subsequent message can reuse the same timer.
            pending.replace(chat, message, 0L);
            return;
        }
        if (pending.size() >= 4096 && !pending.containsKey(chat)) return;
        if (pending.put(chat, message) != null) return;
        workers.schedule(() -> {
            Long latest = pending.remove(chat);
            try {
                if (latest != null && latest > 0) deliver(chat, latest);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            } catch (IOException | RuntimeException ignored) {
                log.warn("备用消息推送暂不可用，保留未读同步");
            }
        }, 4, TimeUnit.SECONDS);
    }

    void deliver(Chat chat, long message) throws IOException, InterruptedException
    {
        var devices = strings.opsForZSet().reverseRange(DEVICES + chat.user(), 0, 15);
        if (devices == null || devices.isEmpty()) return;
        var values = strings.opsForValue();
        ImUnreadVO unread = null;
        Long mention = null;
        for (String grant : devices) {
            String target = values.get(TARGET + grant);
            if (target == null) continue;
            String[] pair = target.split(":", 2);
            if (pair.length != 2 || !grant.equals(values.get(OWNER + pair[0]))) continue;
            String session = values.get(ImDeviceController.DEVICE + grant);
            if (session == null || !grant.equals(values.get(ImDeviceController.SESSION + session))) continue;
            LoginUser login = redis.getCacheObject(CacheConstants.LOGIN_TOKEN_KEY + session);
            if (login == null || !Objects.equals(login.getUserid(), chat.user()) ||
                    !session.equals(login.getToken()) || !permissions.loadLoginPermissions(login)) continue;
            if (unread == null) {
                unread = conversations.deviceUnread(chat.user());
                // 免打扰的群按 @我 的那条消息去重，之后的普通消息不会再次推送。
                if (chat.group()) mention = conversations.mutedGroupMention(chat.user(), chat.id());
            }
            if ((chat.group() ? unread.getGroups() : unread.getConversations()).getOrDefault(chat.id(), 0) <= 0) return;
            if (ImDeviceController.revision(ImDeviceController.counts(unread)).equals(values.get(ACK + grant))) continue;
            String once = "im:push:once:" + grant + ":" + chat.key() + ":" + (mention == null ? message : mention);
            Duration remembered = mention == null ? Duration.ofMinutes(5) : Duration.ofDays(1);
            if (!Boolean.TRUE.equals(values.setIfAbsent(once, "1", remembered))) continue;
            if (!target.equals(values.get(TARGET + grant)) || !grant.equals(values.get(OWNER + pair[0]))) continue;
            if (!client.send(pair[0], pair[1], chat.key())) log.warn("备用推送未被受理，请检查通道配置与配额");
        }
    }

    @PreDestroy
    void close() { workers.shutdownNow(); }
}
