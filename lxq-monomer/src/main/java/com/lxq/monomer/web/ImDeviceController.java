package com.lxq.monomer.web;

import com.lxq.cloud.module.im.realtime.ImUnreadSignals;
import com.lxq.cloud.module.im.service.ImConversationService;
import com.lxq.cloud.module.im.vo.ImUnreadVO;
import com.lxq.cloud.module.im.vo.ImNotificationPreview;
import com.lxq.common.core.constant.CacheConstants;
import com.lxq.common.core.domain.R;
import com.lxq.common.redis.service.RedisService;
import com.lxq.common.security.annotation.RequiresLogin;
import com.lxq.common.security.utils.SecurityUtils;
import com.lxq.system.api.model.LoginUser;
import com.lxq.system.service.ISysPermissionService;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.context.request.async.DeferredResult;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** 普通订阅只返回未读计数。预览另需登录后单独签发的设备凭据，两者都不能登录或续期。 */
@RestController
@RequestMapping("/api/im/device")
public class ImDeviceController
{
    private static final SecureRandom RANDOM = new SecureRandom();
    static final String SESSION = "im:device:session:";
    static final String DEVICE = "im:device:key:";
    private static final String DETAILS = "im:device:details:";
    // Redis 6.2 之前不支持 GETDEL。原子取走正向映射后，即使反向映射尚未删除也无法再鉴权。
    private static final DefaultRedisScript<String> REVOKE = new DefaultRedisScript<>(
            "local g = redis.call('GET',KEYS[1]); if g then redis.call('DEL',KEYS[1]) end; return g", String.class);
    private final StringRedisTemplate strings;
    private final RedisService redis;
    private final ISysPermissionService permissions;
    private final ImConversationService conversations;
    private final ImUnreadSignals signals;
    private final DevicePush push;

    public ImDeviceController(StringRedisTemplate strings, RedisService redis, ISysPermissionService permissions,
                              ImConversationService conversations, ImUnreadSignals signals, DevicePush push)
    {
        this.strings = strings;
        this.redis = redis;
        this.permissions = permissions;
        this.conversations = conversations;
        this.signals = signals;
        this.push = push;
    }

    @PostMapping("/subscription")
    @RequiresLogin
    public ResponseEntity<?> subscribe()
    {
        String session = SecurityUtils.getUserKey();
        long ttl = redis.getExpire(CacheConstants.LOGIN_TOKEN_KEY + session);
        if (ttl <= 0) return unauthorized();
        Duration expiry = Duration.ofSeconds(Math.min(ttl, CacheConstants.EXPIRATION * 60));
        byte[] random = new byte[32];
        RANDOM.nextBytes(random);
        String key = SESSION + session;
        var values = strings.opsForValue();
        values.setIfAbsent(key, HexFormat.of().formatHex(random), expiry);
        String grant = values.get(key);
        if (grant == null) return unauthorized();
        strings.expire(key, expiry);
        values.set(DEVICE + grant, session, expiry);
        var result = new TreeMap<>(Map.of("owner", String.valueOf(SecurityUtils.getUserId()), "grant", grant));
        if (!push.key().isEmpty()) result.put("pushKey", push.key());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(R.ok(result));
    }

    @PostMapping("/details")
    @RequiresLogin
    public ResponseEntity<?> enableDetails()
    {
        String session = SecurityUtils.getUserKey();
        var values = strings.opsForValue();
        String grant = values.get(SESSION + session);
        long ttl = redis.getExpire(CacheConstants.LOGIN_TOKEN_KEY + session);
        if (grant == null || ttl <= 0 || !session.equals(values.get(DEVICE + grant))) return unauthorized();
        byte[] random = new byte[32];
        RANDOM.nextBytes(random);
        String token = HexFormat.of().formatHex(random);
        values.set(DETAILS + grant, token, Duration.ofSeconds(Math.min(ttl, CacheConstants.EXPIRATION * 60)));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(R.ok(Map.of(
                "owner", String.valueOf(SecurityUtils.getUserId()), "token", token)));
    }

    @DeleteMapping("/details")
    @RequiresLogin
    public R<Void> disableDetails()
    {
        String grant = strings.opsForValue().get(SESSION + SecurityUtils.getUserKey());
        if (grant != null) strings.delete(DETAILS + grant);
        return R.ok();
    }

    @PostMapping("/push")
    @RequiresLogin
    public R<Void> registerPush(@RequestBody DevicePush.Registration registration)
    {
        String session = SecurityUtils.getUserKey();
        String grant = strings.opsForValue().get(SESSION + session);
        long ttl = redis.getExpire(CacheConstants.LOGIN_TOKEN_KEY + session);
        if (grant == null || ttl <= 0 || !session.equals(strings.opsForValue().get(DEVICE + grant)))
            return R.fail("请先开启新消息通知");
        return push.bind(SecurityUtils.getUserId(), grant, registration,
                Duration.ofSeconds(Math.min(ttl, CacheConstants.EXPIRATION * 60))) ? R.ok() : R.fail("备用推送配置不匹配");
    }

    @DeleteMapping("/push")
    @RequiresLogin
    public R<Void> removePush()
    {
        String grant = strings.opsForValue().get(SESSION + SecurityUtils.getUserKey());
        if (grant != null) push.remove(SecurityUtils.getUserId(), grant);
        return R.ok();
    }

    @DeleteMapping("/subscription")
    @RequiresLogin
    public R<Void> unsubscribe()
    {
        String grant = strings.execute(REVOKE, List.of(SESSION + SecurityUtils.getUserKey()));
        if (grant != null) {
            strings.delete(DEVICE + grant);
            strings.delete(DETAILS + grant);
            push.remove(SecurityUtils.getUserId(), grant);
        }
        signals.changed(SecurityUtils.getUserId());
        return R.ok();
    }

    private static ResponseEntity<Void> unauthorized()
    {
        return ResponseEntity.status(401).cacheControl(CacheControl.noStore()).build();
    }

    @GetMapping("/unread")
    public DeferredResult<ResponseEntity<?>> unread(
            @RequestHeader(value = "X-Device-Grant", defaultValue = "") String grant,
            @RequestHeader(value = "X-Unread-Cursor", defaultValue = "") String cursor,
            @RequestHeader(value = "X-Device-Preview", defaultValue = "") String token)
    {
        var idle = ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
        var result = new DeferredResult<ResponseEntity<?>>(55000L, idle);
        var values = strings.opsForValue();
        String session = grant.matches("[0-9a-f]{64}") ? values.get(DEVICE + grant) : null;
        LoginUser login = session == null ? null : redis.getCacheObject(CacheConstants.LOGIN_TOKEN_KEY + session);
        if (login == null || login.getUserid() == null || !session.equals(login.getToken())
                || !grant.equals(values.get(SESSION + session)) || !permissions.loadLoginPermissions(login))
        {
            result.setResult(unauthorized());
            return result;
        }
        // 网页可能在长时间前台使用中续期。仅跟随主会话的剩余时间，设备请求不能续期主会话。
        long ttl = redis.getExpire(CacheConstants.LOGIN_TOKEN_KEY + session);
        if (ttl <= 0)
        {
            result.setResult(unauthorized());
            return result;
        }
        Duration expiry = Duration.ofSeconds(Math.min(ttl, CacheConstants.EXPIRATION * 60));
        strings.expire(SESSION + session, expiry);
        strings.expire(DEVICE + grant, expiry);
        Long user = login.getUserid();
        // 先挂起再读库，防止查询与订阅之间漏掉一次提交。唤醒只回 204，再次请求要重新鉴权。
        Runnable remove = cursor.isEmpty() ? () -> {} :
                signals.subscribe(user, session, () -> result.setResult(idle));
        result.onCompletion(remove);
        try
        {
            Map<String, Integer> counts = counts(conversations.unreadSummary(user));
            String countsRevision = revision(counts);
            boolean preview = token.matches("[0-9a-f]{64}") && token.equals(values.get(DETAILS + grant));
            Map<String, ImNotificationPreview> details = Map.of();
            if (preview) {
                strings.expire(DETAILS + grant, expiry);
                try {
                    details = conversations.notificationPreviews(user, counts);
                } catch (org.springframework.dao.DataAccessException failure) {
                    // Do not log SQL arguments or message content. The count-only subscription still works.
                    org.slf4j.LoggerFactory.getLogger(ImDeviceController.class)
                            .warn("消息预览查询失败，已回退到未读数 ({})", failure.getClass().getSimpleName());
                }
                preview = token.equals(values.get(DETAILS + grant)) && grant.equals(values.get(SESSION + session));
                if (!preview) details = Map.of();
            }
            String revision = details.isEmpty() ? countsRevision : digest(countsRevision + token + details);
            if (revision.equals(cursor)) push.acknowledge(grant, countsRevision);
            if (!revision.equals(cursor))
            {
                remove.run();
                Map<String, Object> body = new TreeMap<>();
                body.put("owner", user.toString());
                body.put("cursor", revision);
                body.put("counts", counts);
                if (!details.isEmpty()) body.put("previews", details);
                if (!token.isEmpty()) body.put("previewAllowed", preview);
                result.setResult(ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body));
            }
            return result;
        }
        catch (RuntimeException error)
        {
            remove.run();
            throw new IllegalStateException("未读订阅暂时不可用", error);
        }
    }

    static Map<String, Integer> counts(ImUnreadVO unread)
    {
        Map<String, Integer> counts = new TreeMap<>();
        unread.getConversations().forEach((id, n) -> { if (n > 0) counts.put(id.toString(), n); });
        unread.getGroups().forEach((id, n) -> { if (n > 0) counts.put("g" + id, n); });
        return counts;
    }

    static String revision(Map<String, Integer> counts)
    {
        return digest(counts.toString());
    }

    private static String digest(String value)
    {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
        }
    }
}
