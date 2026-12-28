package com.lxq.cloud.module.im.federation;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/** 仅供同一站点的 Kizuna 边车使用的适配接口。 */
@RestController
@RequestMapping(ImFederationAdapterController.PATH)
@ConditionalOnProperty(name = "lxq.im.federation.enabled", havingValue = "true")
public class ImFederationAdapterController
{
    public static final String PATH = "/internal/kizuna/adapter/v1";

    private static final Logger log = LoggerFactory.getLogger(ImFederationAdapterController.class);
    private final ImFederationStore store;
    private final ImFederationBotFunctions botFunctions;

    public ImFederationAdapterController(ImFederationStore store, ImFederationBotFunctions botFunctions)
    {
        this.store = store;
        this.botFunctions = botFunctions;
    }

    @GetMapping("/capabilities")
    Map<String, Object> capabilities()
    {
        return Map.of("adapter_version", "v1", "capabilities", List.of("core.text", "core.media",
                        "core.media.file", "core.media.voice", "core.reply", "core.redact",
                        "core.read", "core.dm", "core.edit", "ext.sticker", "ext.reaction", "ext.pat",
                        "core.governance", "core.ephemeral", "core.draft", "ext.poll", "ext.card", "ext.bot.functions"),
                "supports_push", false);
    }

    @GetMapping("/bot-functions")
    Map<String, Object> botFunctions()
    {
        return botFunctions.catalog();
    }

    @PostMapping("/bot-functions/{name}/preview")
    Map<String, Object> previewBotFunction(@PathVariable("name") String name, @RequestBody JsonNode body)
    {
        return botFunctions.preview(name, body);
    }

    @PostMapping("/bot-functions/{name}/execute")
    Map<String, Object> executeBotFunction(@PathVariable("name") String name, @RequestBody JsonNode body)
    {
        return botFunctions.execute(name, body);
    }

    @GetMapping("/media/{id}")
    ResponseEntity<Resource> media(@PathVariable("id") String id)
    {
        ImFederationMedia.Download media = store.downloadMedia(id);
        // Spring MVC 针对 Resource 自动处理 Range，并从文件流写出响应。
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(media.mimeType()))
                .header("X-Content-Type-Options", "nosniff").body(media.resource());
    }

    @RequestMapping(path = "/media/{id}", method = RequestMethod.HEAD)
    ResponseEntity<Void> mediaHead(@PathVariable("id") String id) throws IOException
    {
        ImFederationMedia.Download media = store.downloadMedia(id);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(media.mimeType()))
                .contentLength(media.resource().contentLength())
                .header(HttpHeaders.ACCEPT_RANGES, "bytes")
                .header("X-Content-Type-Options", "nosniff").build();
    }

    @PostMapping("/rooms/{groupId}/ephemeral")
    ResponseEntity<Void> ephemeral(@PathVariable("groupId") String groupId, @RequestBody JsonNode body)
    {
        store.applyEphemeral(ImFederationStore.positiveId(groupId), body);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/outbox")
    Map<String, Object> outbox(@RequestParam(name = "after", defaultValue = "") String after,
                               @RequestParam(name = "limit", defaultValue = "50") int limit,
                               @RequestParam(name = "wait", defaultValue = "0") int wait) throws InterruptedException
    {
        if (wait < 0 || wait > 30) throw ImFederationFailure.invalid("等待时长须在 0 至 30 秒");
        return store.pollOutbox(after, limit(limit), wait);
    }

    @GetMapping("/shadow-users")
    Map<String, Object> shadows(@RequestParam(name = "after", defaultValue = "") String after,
                                @RequestParam(name = "limit", defaultValue = "50") int limit)
    {
        return store.shadows(ImFederationStore.cursor(after), limit(limit));
    }

    @GetMapping("/shadow-users/{address}")
    Map<String, Object> shadow(@PathVariable("address") String address)
    {
        return store.shadow(address);
    }

    @PutMapping("/shadow-users")
    Map<String, Object> upsertShadow(@RequestBody JsonNode body)
    {
        return store.upsertShadow(body);
    }

    @PostMapping("/shadow-users/{address}/anonymize")
    Map<String, Object> anonymizeShadow(@PathVariable("address") String address, @RequestBody JsonNode body)
    {
        return store.anonymizeShadow(address, body);
    }

    @GetMapping("/mirror-rooms")
    Map<String, Object> mirrors(@RequestParam(name = "after", defaultValue = "") String after,
                                @RequestParam(name = "limit", defaultValue = "50") int limit)
    {
        return store.mirrors(ImFederationStore.cursor(after), limit(limit));
    }

    @GetMapping("/mirror-rooms/{address}")
    Map<String, Object> mirror(@PathVariable("address") String address)
    {
        return store.mirrorByAddress(address);
    }

    @PutMapping("/mirror-rooms")
    Map<String, Object> upsertMirror(@RequestBody JsonNode body)
    {
        return store.upsertMirror(body);
    }

    @GetMapping("/users/{id}")
    Map<String, Object> profile(@PathVariable("id") String id)
    {
        if (id.startsWith(ImFederatedBot.PREFIX)) return store.botProfile(id);
        return store.profile(ImFederationStore.positiveId(id));
    }

    @GetMapping("/rooms")
    Map<String, Object> rooms(@RequestParam(name = "role", defaultValue = "") String role,
                              @RequestParam(name = "after", defaultValue = "") String after,
                              @RequestParam(name = "limit", defaultValue = "50") int limit)
    {
        return store.roomList(role, ImFederationStore.cursor(after), limit(limit));
    }

    @GetMapping("/rooms/{groupId}")
    Map<String, Object> room(@PathVariable("groupId") String groupId)
    {
        return store.getRoom(ImFederationStore.positiveId(groupId));
    }

    @GetMapping("/rooms/{groupId}/members")
    Map<String, Object> members(@PathVariable("groupId") String groupId)
    {
        return store.roomMembers(ImFederationStore.positiveId(groupId));
    }

    @PutMapping("/rooms/{groupId}/members/{address}")
    Map<String, Object> memberChange(@PathVariable("groupId") String groupId, @PathVariable("address") String address,
                                      @RequestBody JsonNode body)
    {
        return store.applyMemberChange(ImFederationStore.positiveId(groupId), address, body);
    }

    @PutMapping("/rooms/{groupId}/federation")
    Map<String, Object> enable(@PathVariable("groupId") String groupId, @RequestBody JsonNode body)
    {
        long actor = actor(body);
        if (!"owner".equals(body.path("role").asText()) || !store.domain().equals(body.path("owner_domain").asText()))
            throw ImFederationFailure.invalid("本地群须以归属站身份开启联邦");
        return store.enable(ImFederationStore.positiveId(groupId), actor,
                ImFederationStore.requiredText(body, "federation_room_id"));
    }

    @DeleteMapping("/rooms/{groupId}/federation")
    Map<String, Object> disable(@PathVariable("groupId") String groupId,
                                 @RequestParam(name = "actor_local_user_id", required = false) String actor)
    {
        return store.disable(ImFederationStore.positiveId(groupId), actor == null ? null : ImFederationStore.positiveId(actor));
    }

    @PostMapping("/rooms/{groupId}/invitations")
    Map<String, Object> invite(@PathVariable("groupId") String groupId, @RequestBody JsonNode body)
    {
        return store.invite(ImFederationStore.positiveId(groupId), actor(body),
                ImFederationStore.requiredText(body, "target_federation_id"), ImFederationStore.requiredText(body, "txn_id"));
    }

    @GetMapping("/rooms/{groupId}/messages")
    Map<String, Object> messages(@PathVariable("groupId") String groupId,
                                 @RequestParam(name = "federation_id", defaultValue = "") String address,
                                 @RequestParam(name = "after", defaultValue = "") String after,
                                 @RequestParam(name = "limit", defaultValue = "50") int limit)
    {
        return store.messageList(ImFederationStore.positiveId(groupId), address, ImFederationStore.cursor(after), limit(limit));
    }

    @PostMapping("/rooms/{groupId}/messages")
    Map<String, Object> writeMessage(@PathVariable("groupId") String groupId, @RequestBody JsonNode body)
    {
        return store.writeMessage(ImFederationStore.positiveId(groupId), body);
    }

    @PostMapping("/rooms/{groupId}/messages/ack")
    Map<String, Object> ackMessage(@PathVariable("groupId") String groupId, @RequestBody JsonNode body)
    {
        return store.ackMessage(ImFederationStore.positiveId(groupId), body);
    }

    @PostMapping("/rooms/{groupId}/messages/reject")
    ResponseEntity<Void> rejectMessage(@PathVariable("groupId") String groupId, @RequestBody JsonNode body)
    {
        store.rejectMessage(ImFederationStore.positiveId(groupId), body);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/rooms/{groupId}/messages/{address}/redact")
    Map<String, Object> redactMessage(@PathVariable("groupId") String groupId, @PathVariable("address") String address,
                                      @RequestBody JsonNode body)
    {
        return store.redactMessage(ImFederationStore.positiveId(groupId), address, body);
    }

    @PatchMapping("/rooms/{groupId}/messages/{address}")
    Map<String, Object> editMessage(@PathVariable("groupId") String groupId, @PathVariable("address") String address,
                                    @RequestBody JsonNode body)
    {
        return store.applyEdit(ImFederationStore.positiveId(groupId), address, body);
    }

    @PutMapping("/rooms/{groupId}/messages/{address}/reactions")
    Map<String, Object> reaction(@PathVariable("groupId") String groupId, @PathVariable("address") String address,
                                 @RequestBody JsonNode body)
    {
        return store.applyReaction(ImFederationStore.positiveId(groupId), address, body);
    }

    @PostMapping("/direct-messages")
    Map<String, Object> directMessage(@RequestBody JsonNode body)
    {
        long user = ImFederationStore.positiveId(ImFederationStore.requiredText(body, "initiator_local_user_id"));
        if (ImFederationStore.isShadowId(user)) throw ImFederationFailure.shadowForbidden();
        return store.openDirectMessage(user, body);
    }

    @PutMapping("/rooms/{groupId}/read-receipts")
    Map<String, Object> readReceipt(@PathVariable("groupId") String groupId, @RequestBody JsonNode body)
    {
        return store.applyReadReceipt(ImFederationStore.positiveId(groupId), body);
    }

    @ExceptionHandler(ImFederationFailure.class)
    ResponseEntity<Map<String, Object>> contractFailure(ImFederationFailure e)
    {
        return failure(e.status(), e.code(), e.getMessage(), false);
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class})
    ResponseEntity<Map<String, Object>> invalid()
    {
        return failure(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "联邦请求格式无效", false);
    }

    @ExceptionHandler(DuplicateKeyException.class)
    ResponseEntity<Map<String, Object>> duplicate()
    {
        return failure(HttpStatus.CONFLICT, "CONFLICT", "联邦 ID 或序号已被使用", false);
    }

    @ExceptionHandler(DataAccessException.class)
    ResponseEntity<Map<String, Object>> databaseFailure(DataAccessException e)
    {
        log.error("Kizuna 适配数据库操作失败 ({})", e.getClass().getSimpleName());
        return failure(HttpStatus.SERVICE_UNAVAILABLE, "INTERNAL_ERROR", "联邦数据暂不可用", true);
    }

    private static ResponseEntity<Map<String, Object>> failure(HttpStatus status, String code, String message, boolean retryable)
    {
        return ResponseEntity.status(status).body(Map.of("error", Map.of("code", code, "message", message, "retryable", retryable)));
    }

    private static int limit(int limit)
    {
        if (limit < 1 || limit > 200) throw ImFederationFailure.invalid("分页大小须在 1 至 200");
        return limit;
    }

    private static long actor(JsonNode body)
    {
        long user = ImFederationStore.positiveId(ImFederationStore.requiredText(body, "actor_local_user_id"));
        if (ImFederationStore.isShadowId(user)) throw ImFederationFailure.shadowForbidden();
        return user;
    }
}
