package com.lxq.cloud.module.im.group.service;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.common.core.exception.ServiceException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

/** 站点向受信任的本机 Kizuna 管理监听提交操作。 */
@Component
public class ImFederationControlClient
{
    private static final Logger log = LoggerFactory.getLogger(ImFederationControlClient.class);
    private static final Duration TIMEOUT = Duration.ofSeconds(5);

    private final HttpClient client = HttpClient.newBuilder().connectTimeout(TIMEOUT).build();
    private final ObjectMapper json;
    private final URI origin;
    private final String secret;
    private final String domain;

    public ImFederationControlClient(ObjectMapper json,
                                     @Value("${lxq.im.federation.enabled:false}") boolean enabled,
                                     @Value("${lxq.im.federation.control-url:}") String url,
                                     @Value("${lxq.im.federation.control-secret:}") String secret,
                                     @Value("${lxq.im.federation.domain:}") String domain)
    {
        this.json = json;
        this.origin = enabled && !url.isBlank() && !secret.isBlank() && !domain.isBlank()
                ? parseOrigin(url) : null;
        this.secret = secret;
        this.domain = domain;
    }

    public boolean available()
    {
        return origin != null;
    }

    public String localAddress(Long userId)
    {
        return available() ? userId + "@" + domain : null;
    }

    public void enable(Long groupId, Long actorId)
    {
        roomOperation(groupId, actorId, "federate");
    }

    public void disable(Long groupId, Long actorId)
    {
        roomOperation(groupId, actorId, "unfederate");
    }

    public void sendEphemeral(Long groupId, long actorId, String kind, boolean active, long ttlMs)
    {
        if (!available()) return;
        var body = json.createObjectNode().put("kind", kind).put("actor_local_user_id", Long.toString(actorId))
                .put("active", active).put("ttl_ms", ttlMs);
        if (groupId != null) body.put("local_room_id", groupId.toString());
        var request = HttpRequest.newBuilder(origin.resolve("/local/v1/ephemeral")).timeout(TIMEOUT)
                .header("Authorization", "Bearer " + secret).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString())).build();
        client.sendAsync(request, HttpResponse.BodyHandlers.discarding()).exceptionally(failure -> null);
    }

    public Long openDirectMessage(long userId, String address)
    {
        String txn = UUID.nameUUIDFromBytes((userId + ":" + address).getBytes(StandardCharsets.UTF_8)).toString();
        String body = json.createObjectNode().put("initiator_local_user_id", Long.toString(userId))
                .put("target_federation_id", address).put("txn_id", txn).toString();
        long groupId = call("/local/v1/direct-messages", HttpRequest.BodyPublishers.ofString(body))
                .path("local_room_id").asLong();
        if (groupId <= 0) throw new ServiceException("暂时无法打开跨站私聊，请稍后再试");
        return groupId;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record BotCommand(String name, List<String> aliases, String description, String source,
                             @JsonAlias("requires_mention") boolean requiresMention) {}

    /** 其他站点机器人在本群接受的命令，由边车向对端查询。对端不支持或暂时不可用时返回空列表。 */
    public List<BotCommand> botCommands(Long groupId, String address)
    {
        if (!available()) return List.of();
        try
        {
            JsonNode items = call("/local/v1/rooms/" + groupId + "/members/" + address + "/commands", null).path("items");
            return items.isArray() ? json.convertValue(items, new TypeReference<List<BotCommand>>() {}) : List.of();
        }
        catch (ServiceException | IllegalArgumentException exception)
        {
            log.debug("未取得 {} 的命令：{}", address, exception.getMessage());
            return List.of();
        }
    }

    /** 撤回申请（withdraw）或收回授权（revoke），由边车核对操作者。 */
    public void changeCard(String cardId, long actorId, String operation)
    {
        if (!available()) throw new ServiceException("本站暂未开放群联邦");
        HttpRequest request = HttpRequest.newBuilder(origin.resolve("/local/v1/cards/" + cardId + "/" + operation))
                .timeout(TIMEOUT).header("Authorization", "Bearer " + secret).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"actor_local_user_id\":\"" + actorId + "\"}")).build();
        try
        {
            int status = client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
            if (status == 403) throw new ServiceException("这张卡片不归你处理");
            if (status == 404 || status == 409) throw new ServiceException("这张卡片已经处理过，或者过期了");
            if (status < 200 || status >= 300) throw new ServiceException("联邦服务暂时无法处理请求，请稍后再试");
        }
        catch (IOException exception)
        {
            throw new ServiceException("联邦服务暂时不可用，请稍后再试");
        }
        catch (InterruptedException exception)
        {
            Thread.currentThread().interrupt();
            throw new ServiceException("联邦服务请求已中断，请稍后再试");
        }
    }

    private void roomOperation(Long groupId, Long actorId, String operation)
    {
        call("/local/v1/rooms/" + groupId + "/" + operation,
                HttpRequest.BodyPublishers.ofString("{\"actor_local_user_id\":\"" + actorId + "\"}"));
    }

    public void requirePeer(String peerDomain)
    {
        JsonNode peers = call("/local/v1/peers", null).path("items");
        for (JsonNode peer : peers)
        {
            if (peerDomain.equals(peer.path("domain").asText()))
            {
                return;
            }
        }
        throw new ServiceException("站点 " + peerDomain + " 尚未配置为联邦对端，请联系管理员完成站点互联后再邀请");
    }

    private JsonNode call(String path, HttpRequest.BodyPublisher body)
    {
        if (!available())
        {
            throw new ServiceException("本站暂未开放群联邦");
        }
        HttpRequest.Builder request = HttpRequest.newBuilder(origin.resolve(path))
                .timeout(TIMEOUT)
                .header("Authorization", "Bearer " + secret);
        if (body != null)
        {
            request.header("Content-Type", "application/json").POST(body);
        }
        try
        {
            HttpResponse<String> response = client.send(request.build(), HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 409)
            {
                throw new ServiceException("该群联邦状态已变化，请刷新后再试");
            }
            if (response.statusCode() < 200 || response.statusCode() >= 300)
            {
                String code = json.readTree(response.body()).path("error").path("code").asText();
                if ("DM_FORBIDDEN".equals(code))
                    throw new ServiceException("请先与对方加入同一个跨站群，并确认对方已允许远端用户发起私聊");
                if ("PEER_NOT_ALLOWED".equals(code))
                    throw new ServiceException("对端尚未开放与本站的联邦连接，请联系管理员");
                if ("USER_NOT_FOUND".equals(code))
                    throw new ServiceException("未找到该联邦地址对应的用户");
                throw new ServiceException("联邦服务暂时无法处理请求，请稍后再试");
            }
            return json.readTree(response.body());
        }
        catch (IOException exception)
        {
            throw new ServiceException("联邦服务暂时不可用，请稍后再试");
        }
        catch (InterruptedException exception)
        {
            Thread.currentThread().interrupt();
            throw new ServiceException("联邦服务请求已中断，请稍后再试");
        }
    }

    private static URI parseOrigin(String url)
    {
        URI uri = URI.create(url);
        if (!("http".equals(uri.getScheme()) || "https".equals(uri.getScheme()))
                || uri.getHost() == null || uri.getUserInfo() != null || uri.getQuery() != null
                || uri.getFragment() != null || !(uri.getPath().isEmpty() || "/".equals(uri.getPath())))
        {
            throw new IllegalArgumentException("lxq.im.federation.control-url 必须为 HTTP(S) 源地址");
        }
        return uri;
    }
}
