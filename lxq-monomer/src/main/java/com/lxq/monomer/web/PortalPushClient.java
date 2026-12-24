package com.lxq.monomer.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Map;

/** Only a single Android registration is addressed. No message content or login credentials. */
@Component
class PortalPushClient
{
    private final ObjectMapper json;
    private final String appKey;
    private final String packageName;
    private final String authorization;
    private final HttpClient client;

    PortalPushClient(ObjectMapper json, @Value("${im.push.app-key:}") String appKey,
                     @Value("${im.push.master-secret:}") String secret,
                     @Value("${im.push.package-name:com.lxq.yunmenhu}") String packageName)
    {
        this.json = json;
        this.appKey = appKey;
        this.packageName = packageName;
        boolean enabled = appKey.matches("[0-9a-fA-F]{24}") && secret.matches("[0-9a-zA-Z_-]{16,128}")
                && packageName.matches("com\\.lxq\\.yunmenhu(\\.debug)?");
        authorization = enabled ? "Basic " + Base64.getEncoder().encodeToString(
                (appKey + ":" + secret).getBytes(StandardCharsets.US_ASCII)) : "";
        client = enabled ? HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3))
                .followRedirects(HttpClient.Redirect.NEVER).build() : null;
    }

    String key() { return client == null ? "" : appKey; }

    byte[] payload(String rid, String instance, String chat) throws IOException
    {
        String intent = "intent:#Intent;action=" + packageName + ".OPEN_PUSH;component=" +
                packageName + "/com.lxq.yunmenhu.MainActivity;end";
        var android = Map.of("title", "云门户", "alert", "你有新的聊天消息", "channel_id", "chat.messages",
                "intent", Map.of("url", intent), "extras", Map.of("instance", instance, "chat", chat));
        // The free plan uses JPush first, then any authorized manufacturer channels.
        return json.writeValueAsBytes(Map.of("platform", List.of("android"),
                "audience", Map.of("registration_id", List.of(rid)),
                "notification", Map.of("android", android), "options", Map.of("time_to_live", 90)));
    }

    boolean send(String rid, String instance, String chat) throws IOException, InterruptedException
    {
        if (client == null) return false;
        var request = HttpRequest.newBuilder(URI.create("https://api.jpush.cn/v3/push"))
                .timeout(Duration.ofSeconds(5)).header("Authorization", authorization)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofByteArray(payload(rid, instance, chat))).build();
        var response = client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        return response.statusCode() == 200 && json.readTree(response.body()).hasNonNull("msg_id");
    }
}
