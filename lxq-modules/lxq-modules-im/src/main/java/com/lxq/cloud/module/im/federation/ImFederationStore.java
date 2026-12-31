package com.lxq.cloud.module.im.federation;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

import javax.sql.DataSource;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.lxq.cloud.module.im.attachment.ImAttachmentDescriptor;
import com.lxq.cloud.module.im.attachment.ImAttachmentService;
import com.lxq.cloud.module.im.collab.entity.ImGroupTask;
import org.springframework.context.annotation.Lazy;
import com.lxq.cloud.module.im.group.entity.ImGroup;
import com.lxq.cloud.module.im.group.entity.ImGroupMember;
import com.lxq.cloud.module.im.group.entity.ImGroupMessage;
import com.lxq.cloud.module.im.group.event.ImGroupActionEvent;
import com.lxq.cloud.module.im.group.event.ImGroupMessageCreatedEvent;
import com.lxq.cloud.module.im.group.mapper.ImGroupMapper;
import com.lxq.cloud.module.im.group.mapper.ImGroupMemberMapper;
import com.lxq.cloud.module.im.group.mapper.ImGroupMessageMapper;
import com.lxq.cloud.module.im.group.service.ImGroupBotService;
import com.lxq.cloud.module.im.group.service.ImGroupNoticeContent;
import com.lxq.cloud.module.im.group.service.ImMentionCodec;
import com.lxq.cloud.module.im.group.vo.ImGroupEventVO;
import com.lxq.cloud.module.im.group.vo.ImGroupMemberVO;
import com.lxq.cloud.module.im.group.vo.ImGroupMessageVO;
import com.lxq.cloud.module.im.group.vo.ImMentionVO;
import com.lxq.cloud.module.im.group.vo.ImSiteBadge;
import com.lxq.cloud.module.im.mapper.ImStickerFavoriteMapper;
import com.lxq.cloud.module.im.realtime.ImRealtimePublisher;
import com.lxq.cloud.module.im.service.ImMessageContentValidator;
import com.lxq.cloud.module.im.service.ImMediaQuote;
import com.lxq.common.core.exception.ServiceException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** 联邦映射和出站事件与 IM 业务数据在同一个事务内持久化。 */
@Service
public class ImFederationStore
{
    static final String TEXT = "kizuna.message.text";
    static final String MEDIA = "kizuna.message.media";
    static final String STICKER = "kizuna.ext.sticker";
    private static final String PAT = "kizuna.ext.pat";
    private static final String EDIT = "kizuna.message.edit";
    private static final String REACTION = "kizuna.ext.reaction.set";
    private static final String INVITE_REVOKED = "联邦邀请已撤销";
    private static final String POLL_CREATE = "kizuna.ext.poll.create";
    private static final String POLL_VOTE = "kizuna.ext.poll.vote";
    private static final String POLL_CLOSE = "kizuna.ext.poll.close";
    private static final String CARD_CREATE = "kizuna.ext.card.create";
    private static final String CARD_ANSWER = "kizuna.ext.card.answer";
    /** 会话列表与旧客户端据此显示一行文字，完整卡片存在联邦映射的 payload 里。 */
    private static final String CARD_PREFIX = "[卡片] ";
    private static final int CARD_VERSION = 1;
    private static final String READ_ADVANCE = "kizuna.read.advance";
    /** 语音时长（秒）的跨站扩展字段，Violet 等对端不识别时直接忽略。 */
    private static final String VOICE_DURATION = "lxq_voice_duration";
    private static final long SHADOW_USER_START = 8_000_000_000_000_000L;
    private static final Pattern USER_ADDRESS = Pattern.compile("[A-Za-z0-9._-]{1,64}@[a-z0-9][a-z0-9.:-]{0,252}");
    private static final Pattern EVENT_ADDRESS = Pattern.compile("[A-Za-z0-9]{1,64}@[a-z0-9][a-z0-9.:-]{0,252}");
    private static final Pattern GALLERY_MEDIA_ID = Pattern.compile(
            "(lxq-[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12})-([2-9])");
    private static final Logger log = LoggerFactory.getLogger(ImFederationStore.class);
    private static final long MAX_DRAFT_TTL_MS = 60000;
    private static final String MESSAGE_COLUMNS = """
            SELECT f.*, m.sender_id, m.msg_type, m.send_time, s.federation_id AS sender_federation_id
              FROM im_federation_message f
              JOIN im_group_message m ON m.id = f.message_id
              LEFT JOIN im_federation_shadow_user s ON s.user_id = m.sender_id
            """;

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final ImGroupMapper groups;
    private final ImGroupMemberMapper members;
    private final ImGroupMessageMapper messages;
    private final ApplicationEventPublisher events;
    private final ImFederationPreferenceService preferences;
    private final ImFederationMedia media;
    private final ImStickerFavoriteMapper stickerFavorites;
    private final ImFederationPolls polls;
    private final ImAttachmentService attachments;
    private final ImFederationCollaboration collaboration;
    private final ImRealtimePublisher realtime;
    private final boolean enabled;
    private final String domain;
    private final Object outboxSignal = new Object();
    /** 新群通过初始成员快照注册机器人。归属站只在消费 room.federated 时读取该快照。 */
    private static final String BOT_SNAPSHOT_TXN = "lxq-bot-snapshot-v1";
    private volatile Map<Long, Boolean> initializingRoomBots = Map.of();
    /** 跨站对端在线态 TTL 缓存（groupId:shadowUserId / shadowUserId → 过期毫秒时间戳），供会话与成员列表首屏即时展示 */
    private final java.util.concurrent.ConcurrentHashMap<String, Long> remoteRoomPresence = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.ConcurrentHashMap<Long, Long> remoteUserPresence = new java.util.concurrent.ConcurrentHashMap<>();

    public ImFederationStore(@Qualifier("imDataSource") DataSource dataSource, ObjectMapper json,
                             ImGroupMapper groups, ImGroupMemberMapper members, ImGroupMessageMapper messages,
                             ApplicationEventPublisher events, ImFederationPreferenceService preferences, ImFederationMedia media,
                             ImStickerFavoriteMapper stickerFavorites,
                             ImFederationPolls polls, @Lazy ImAttachmentService attachments,
                             @Lazy ImFederationCollaboration collaboration,
                             ImRealtimePublisher realtime,
                             @Value("${lxq.im.federation.enabled:false}") boolean enabled,
                             @Value("${lxq.im.federation.domain:}") String domain)
    {
        this.jdbc = new JdbcTemplate(dataSource);
        this.json = json;
        this.groups = groups;
        this.members = members;
        this.messages = messages;
        this.events = events;
        this.preferences = preferences;
        this.media = media;
        this.stickerFavorites = stickerFavorites;
        this.polls = polls;
        this.attachments = attachments;
        this.collaboration = collaboration;
        this.realtime = realtime;
        this.enabled = enabled;
        this.domain = domain.strip().toLowerCase(Locale.ROOT);
        if (enabled && !USER_ADDRESS.matcher("local@" + this.domain).matches())
        {
            throw new IllegalArgumentException("联邦已启用，但 lxq.im.federation.domain 未配置或无效");
        }
    }

    public boolean isEnabled() { return enabled; }

    public String domain() { return domain; }

    public boolean allowPresence(long userId)
    {
        return enabled && preferences.get(userId).sharePresence();
    }

    public boolean localTyping(long groupId, long userId)
    {
        Room room = findRoom(groupId);
        if (room == null || room.archived() || !isActiveMember(groupId, userId)) return false;
        publishEphemeral(groupId, userId, "typing", true, 4000);
        return true;
    }

    void applyEphemeral(long groupId, JsonNode request)
    {
        Room room = findRoom(groupId);
        if (room == null || room.archived()) return;
        String address = requiredText(request, "sender_federation_id");
        String kind = requiredText(request, "kind");
        if ("draft".equals(kind))
        {
            applyDraft(groupId, address, request);
            return;
        }
        if (!List.of("typing", "presence").contains(kind) || !request.path("active").isBoolean())
            throw ImFederationFailure.invalid("联邦瞬态状态无效");
        Shadow shadow = shadowByAddress(address);
        if (shadow == null || !isActiveMember(groupId, shadow.userId())) return;
        long ttl = Math.min(90000, Math.max(1000,
                request.path("ttl_ms").asLong("typing".equals(kind) ? 4000 : 90000)));
        boolean active = request.path("active").asBoolean();
        if ("presence".equals(kind))
        {
            recordRemotePresence(groupId, shadow.userId(), active, ttl);
        }
        publishEphemeral(groupId, shadow.userId(), kind, active, ttl);
    }

    /** 草稿只推给在线成员，不落库。正式消息先到时，迟到的草稿直接丢弃。 */
    private void applyDraft(long groupId, String address, JsonNode request)
    {
        String txn = requiredText(request, "txn_id");
        long rev = request.path("rev").asLong();
        if (rev < 1 || txn.length() > 128) throw ImFederationFailure.invalid("联邦草稿无效");
        Shadow shadow = shadowByAddress(address);
        if (shadow == null || !isActiveMember(groupId, shadow.userId())) return;
        if (first("SELECT 1 FROM im_federation_message WHERE group_id=? AND remote_txn_id=? LIMIT 1",
                (r, i) -> true, groupId, txn) != null) return;
        boolean active = !request.path("cancelled").asBoolean(false);
        ImGroupEventVO event = new ImGroupEventVO();
        event.setGroupId(groupId);
        event.setAction("federation_draft");
        event.setMemberUserId(shadow.userId());
        event.setActive(active);
        event.setTtlMs(Math.min(MAX_DRAFT_TTL_MS, Math.max(1000, request.path("ttl_ms").asLong(MAX_DRAFT_TTL_MS))));
        event.setDraft(new ImGroupEventVO.Draft(txn, rev, active ? shorten(request.path("body").asText(""), 2000) : ""));
        localMembers(groupId).forEach(id -> realtime.publishGroupEvent(id, event));
    }

    private void recordRemotePresence(long groupId, long shadowUserId, boolean active, long ttl)
    {
        String roomKey = groupId + ":" + shadowUserId;
        if (active)
        {
            long expiresAt = System.currentTimeMillis() + ttl;
            remoteRoomPresence.put(roomKey, expiresAt);
            remoteUserPresence.put(shadowUserId, expiresAt);
        }
        else
        {
            remoteRoomPresence.remove(roomKey);
            remoteUserPresence.remove(shadowUserId);
        }
    }

    public boolean isRemoteUserOnline(Long groupId, Long shadowUserId)
    {
        if (shadowUserId == null || !isShadowId(shadowUserId)) return false;
        long now = System.currentTimeMillis();
        if (groupId != null)
        {
            String roomKey = groupId + ":" + shadowUserId;
            Long roomExp = remoteRoomPresence.get(roomKey);
            if (roomExp != null)
            {
                if (roomExp > now) return true;
                remoteRoomPresence.remove(roomKey, roomExp);
            }
        }
        Long userExp = remoteUserPresence.get(shadowUserId);
        if (userExp != null)
        {
            if (userExp > now) return true;
            remoteUserPresence.remove(shadowUserId, userExp);
        }
        return false;
    }

    private void publishEphemeral(long groupId, long userId, String kind, boolean active, long ttl)
    {
        ImGroupEventVO event = new ImGroupEventVO();
        event.setGroupId(groupId);
        event.setAction("federation_" + kind);
        event.setMemberUserId(userId);
        event.setActive(active);
        event.setTtlMs(ttl);
        localMembers(groupId).stream().filter(id -> id != userId).forEach(id -> realtime.publishGroupEvent(id, event));
    }

    public record Room(Long groupId, String federationRoomId, String ownerDomain, String role, boolean archived, String kind)
    {
        public Room(Long groupId, String federationRoomId, String ownerDomain, String role, boolean archived)
        {
            this(groupId, federationRoomId, ownerDomain, role, archived, "group");
        }

        public boolean isDirect()
        {
            return "direct".equals(kind);
        }

        public boolean isOwner()
        {
            return "owner".equals(role);
        }

        public boolean isClosedOwner()
        {
            return archived && isOwner() && !isDirect();
        }

        public boolean isReadOnly()
        {
            return archived && (!isOwner() || isDirect());
        }

        public boolean isBotAddress(String address)
        {
            return !isDirect() && !isOwner() && (ImFederatedBot.PREFIX + federationRoomId).equals(address);
        }
    }

    private static final ObjectMapper BADGE_JSON = new ObjectMapper();
    private static final java.util.Set<String> ORDINARY_ROLE_KEYS = java.util.Set.of(
            "qrdinary_character", "ordinary_character", "common", "user", "member");

    private record Shadow(long userId, String address, String name, String avatar, String avatarMediaId, String bio,
                          boolean anonymized, String updatedAt, boolean bot, List<ImSiteBadge> badges) {}

    private record Message(long messageId, long groupId, long senderId, String federationId, Long seq,
                           String txn, String type, JsonNode content, String fallback, String replyTo,
                           String senderFederationId, boolean redacted, boolean edited, long editSeq, String createdAt,
                           boolean rejected, String remoteTxn) {}

    public Room findRoom(Long groupId)
    {
        return enabled ? first("SELECT * FROM im_federation_room WHERE group_id=?", ImFederationStore::room, groupId) : null;
    }

    public void decorateMessage(ImGroupMessageVO view)
    {
        if (!enabled || view.getMsgId() == null) return;
        Message message = messageById(view.getGroupId(), view.getMsgId());
        if (message != null)
        {
            view.setFederationId(message.federationId());
            view.setFederationSeq(message.seq());
            view.setFederationTxnId(message.remoteTxn());
            view.setFederationStatus(message.seq() != null ? "confirmed" : message.rejected() ? "rejected" : "pending");
            view.setEdited(message.edited() && !message.redacted());
            if (CARD_CREATE.equals(message.type()) && !message.redacted()) view.setFederationCard(cardView(message));
            if (!message.redacted() && message.seq() != null) view.setReactions(reactions(message.messageId()));
        }
        else if (view.getMsgType() != ImMessageContentValidator.TEXT_MESSAGE_TYPE
                && view.getMsgType() != ImMessageContentValidator.QUOTED_MESSAGE_TYPE)
        {
            Room room = findRoom(view.getGroupId());
            if (room != null && !room.archived()) view.setFederationStatus("local");
        }
        if (isShadowId(view.getSenderId()))
        {
            Shadow sender = shadowById(view.getSenderId());
            if (sender != null)
            {
                view.setSenderFederationId(sender.address());
                view.setSenderDisplayName(sender.name());
                view.setSenderAvatar(sender.avatar());
                if (!sender.badges().isEmpty()) view.setSenderSiteBadges(sender.badges());
                if (sender.bot()) view.setSenderBot(true);
                else if (sender.address().startsWith(ImFederatedBot.PREFIX))
                {
                    Room room = findRoom(view.getGroupId());
                    view.setSenderBot(room != null && room.isBotAddress(sender.address()));
                }
            }
        }
    }

    public record DirectPeer(long userId, String federationId, String displayName, String remark, String avatar)
    {
        public String effectiveName()
        {
            if (remark != null && !remark.isBlank()) return remark;
            if (displayName != null && !displayName.isBlank()) return displayName;
            return federationId;
        }
    }

    public DirectPeer directPeer(long groupId, long viewerUserId)
    {
        if (!enabled) return null;
        return first("""
                SELECT s.user_id, s.federation_id, s.display_name, r.remark, s.avatar_url
                  FROM im_group_member m
                  JOIN im_federation_shadow_user s ON s.user_id = m.user_id
                  LEFT JOIN im_friend_remark r
                    ON r.owner_user_id = ? AND r.friend_user_id = s.user_id
                 WHERE m.group_id = ? AND m.status = '0'
                 ORDER BY m.id ASC
                 LIMIT 1
                """, (r, i) -> new DirectPeer(
                r.getLong("user_id"),
                r.getString("federation_id"),
                r.getString("display_name"),
                r.getString("remark"),
                r.getString("avatar_url")), viewerUserId, groupId);
    }

    public void decorateMember(ImGroupMemberVO view)
    {
        if (!enabled || !isShadowId(view.getUserId())) return;
        Shadow shadow = shadowById(view.getUserId());
        if (shadow != null)
        {
            view.setFederationId(shadow.address());
            view.setBot(shadow.bot());
            view.setNickName(shadow.name());
            if (view.getRemark() == null || view.getRemark().isBlank())
            {
                view.setRemark(shadow.name());
            }
            view.setAvatar(shadow.avatar());
            if (!shadow.badges().isEmpty()) view.setSiteBadges(shadow.badges());
            view.setOnline(false);
        }
    }

    @Transactional(transactionManager = "imTransactionManager", propagation = Propagation.MANDATORY)
    public boolean appendMessage(ImGroupMessage message)
    {
        Room room = findRoom(message.getGroupId());
        if (room == null || room.isClosedOwner()) return false;
        if (room.archived()) throw new ServiceException("跨站群已归档");

        String type = TEXT;
        Map<String, Object> payload = new LinkedHashMap<>();
        String body = message.getContent();
        String replyTo = "";
        String mediaId = null;
        if (message.getMsgType() == ImMessageContentValidator.FILE_MESSAGE_TYPE)
        {
            JsonNode descriptor = parsed(body);
            mediaId = "lxq-doc-" + UUID.randomUUID();
            type = MEDIA;
            payload.put("items", List.of(Map.of("media_id", mediaId, "mime_type", descriptor.path("mediaType").asText(),
                    "size", descriptor.path("size").asLong(), "alt", descriptor.path("name").asText())));
            body = "[文件] " + descriptor.path("name").asText();
        }
        else if (message.getMsgType() == ImMessageContentValidator.IMAGE_MESSAGE_TYPE
                || message.getMsgType() == ImMessageContentValidator.VIDEO_MESSAGE_TYPE)
        {
            JsonNode descriptor = parsed(body);
            boolean video = message.getMsgType() == ImMessageContentValidator.VIDEO_MESSAGE_TYPE;
            if (!video && descriptor.path("images").isArray()) return appendImageGallery(room, message, descriptor);
            String url = descriptor.path("url").asText();
            ImFederationMedia.Image source = media.inspectMedia(url);
            if (source == null || source.video() != video || source.audio()) return false;
            mediaId = "lxq-" + UUID.randomUUID();
            if (!video && url.startsWith("/file/statics/stickers/"))
            {
                type = STICKER;
                payload.putAll(Map.of("sticker_id", mediaId, "media_id", mediaId, "mime_type", source.mimeType()));
                body = "[表情]";
            }
            else
            {
                type = MEDIA;
                payload.put("items", List.of(Map.of("media_id", mediaId, "mime_type", source.mimeType(), "size", source.size())));
                body = video ? "[视频]" : "[图片]";
            }
        }
        else if (message.getMsgType() == ImMessageContentValidator.VOICE_MESSAGE_TYPE)
        {
            JsonNode descriptor = parsed(body);
            ImFederationMedia.Image source = media.inspectAudio(descriptor.path("url").asText());
            if (source == null) return false;
            mediaId = "lxq-" + UUID.randomUUID();
            type = MEDIA;
            payload.putAll(voicePayload(mediaId, source, descriptor.path("duration").asInt(0)));
            body = "[语音]";
        }
        else if (message.getMsgType() == ImMessageContentValidator.PAT_MESSAGE_TYPE)
        {
            JsonNode pat = parsed(body);
            long targetId = pat.path("targetId").asLong();
            if (!isShadowId(targetId)) return false;
            Shadow target = shadowById(targetId);
            if (target == null || !isActiveMember(room.groupId(), targetId))
                throw new ServiceException("对方已不在该群中");
            type = PAT;
            payload.put("target", target.address());
            payload.put("action", "拍了拍");
            body = shorten(pat.path("actorNickName").asText() + "拍了拍" + target.name(), 2000);
        }
        else if (message.getMsgType() == ImMessageContentValidator.QUOTED_MESSAGE_TYPE)
        {
            JsonNode quote = parsed(body);
            body = quote.path("text").asText();
            Message target = messageById(message.getGroupId(), quote.path("quoteId").asLong());
            if (target != null)
            {
                if (target.federationId() != null)
                {
                    replyTo = target.federationId();
                    payload.put("reply_to", replyTo);
                    String label = mediaQuoteLabel(target.content(), quote.path("quoteText").asText());
                    if (MEDIA.equals(target.type()) && !label.isEmpty()) payload.put("lxq_reply_media", label);
                }
            }
        }
        else if (message.getMsgType() != ImMessageContentValidator.TEXT_MESSAGE_TYPE)
        {
            return false;
        }
        if (TEXT.equals(type))
        {
            List<ImMentionVO> mentions = ImMentionCodec.parse(message.getMentionJson());
            boolean remote = mentions.stream().anyMatch(m -> m.getUserId() != null && isShadowId(m.getUserId()));
            body = federatedMentionText(body, mentions, this::mentionAddress,
                    remote ? mentionMembers(message.getGroupId(), message.getSenderId()) : List.of(), room);
            if (ImFederationFaces.attach(body, payload, domain)) type = MEDIA;
            else payload.put("body", body);
            List<String> users = mentionedAddresses(mentions, this::mentionAddress);
            if (!users.isEmpty()) payload.put("mentions", Map.of("users", users));
        }
        queueMessage(room, message, type, payload, body, replyTo, mediaId);
        return true;
    }

    private String mentionAddress(long userId)
    {
        if (isShadowId(userId))
        {
            Shadow shadow = shadowById(userId);
            return shadow == null ? null : shadow.address();
        }
        return domain.isEmpty() ? null : userId + "@" + domain;
    }

    /** 正文里的昵称可能重名，另外列出提及的是谁。持有方据此确认消息有没有 @ 机器人，再决定能不能执行。 */
    static List<String> mentionedAddresses(List<ImMentionVO> mentions, java.util.function.LongFunction<String> addressOf)
    {
        return mentions.stream().map(ImMentionVO::getUserId).filter(id -> id != null && id > 0)
                .map(addressOf::apply).filter(Objects::nonNull).distinct().toList();
    }

    /** 跨站成员优先保留公开昵称。重名、保留字和本站成员仍使用准确地址。 */
    static String federatedMentionText(String text, List<ImMentionVO> mentions, java.util.function.LongFunction<String> addressOf,
                                       List<ImFederatedMentionParser.MemberIdentity> members)
    {
        return federatedMentionText(text, mentions, addressOf, members, null);
    }

    static String federatedMentionText(String text, List<ImMentionVO> mentions, java.util.function.LongFunction<String> addressOf,
                                               List<ImFederatedMentionParser.MemberIdentity> members, Room room)
    {
        // 部分站点从正文解析提及。对机器人说话时必须保留准确地址，不能依赖两站昵称一致。
        boolean askingBot = room != null && mentions.stream().anyMatch(m -> m.getUserId() != null
                && (ImGroupBotService.isBotUserId(m.getUserId())
                || isShadowId(m.getUserId()) && (members.stream().anyMatch(member -> member.bot() && member.userId() == m.getUserId())
                || room.isBotAddress(addressOf.apply(m.getUserId())))));
        StringBuilder result = new StringBuilder();
        int cursor = 0;
        for (ImMentionVO mention : mentions)
        {
            Integer start = mention.getStart();
            Integer end = mention.getEnd();
            boolean localBot = ImGroupBotService.isBotUserId(mention.getUserId()) && room != null && room.isOwner();
            if (mention.getUserId() == null || (mention.getUserId() <= 0 && !localBot) || start == null || end == null
                    || start < cursor || start >= end || end > text.length() || text.charAt(start) != '@') continue;
            String address = localBot ? ImFederatedBot.PREFIX + room.federationRoomId() : addressOf.apply(mention.getUserId());
            if (address == null) continue;
            if (!askingBot && isShadowId(mention.getUserId()) && ImFederatedMentionParser.uniqueNickname(mention, members)) continue;
            result.append(text, cursor, start).append('@').append(address);
            cursor = end;
        }
        if (cursor == 0) return text;
        result.append(text, cursor, text.length());
        if (result.codePointCount(0, result.length()) > ImMessageContentValidator.MAX_CONTENT_LENGTH)
            throw new ServiceException("跨站提及后消息过长，请缩短正文或减少提及人数");
        return result.toString();
    }

    // 旧图集只对应一个联邦事件。扩展字段只允许带序号的媒体标签，不转发客户端自报的正文或 URL。
    static String mediaQuoteLabel(JsonNode target, String label)
    {
        JsonNode items = target.path("items");
        if (!items.isArray() || items.size() < 2) return "";
        var quote = ImMediaQuote.parse(label);
        return quote != null && quote.index() < items.size() ? label : "";
    }

    private boolean appendImageGallery(Room room, ImGroupMessage message, JsonNode descriptor)
    {
        JsonNode images = descriptor.path("images");
        if (images.size() < 2 || images.size() > ImMessageContentValidator.MAX_IMAGE_BATCH_SIZE) return false;
        String baseId = "lxq-" + UUID.randomUUID();
        List<Map<String, Object>> items = new ArrayList<>(images.size());
        for (JsonNode image : images)
        {
            ImFederationMedia.Image source = media.inspectMedia(image.path("url").asText());
            if (source == null || source.video() || source.audio()) return false;
            String id = items.isEmpty() ? baseId : baseId + "-" + (items.size() + 1);
            items.add(Map.of("media_id", id, "mime_type", source.mimeType(), "size", source.size()));
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("items", items);
        String caption = descriptor.path("caption").asText().strip();
        if (!caption.isEmpty()) payload.put("caption", caption);
        queueMessage(room, message, MEDIA, payload, caption.isEmpty() ? "[图片]" : caption, "", baseId);
        return true;
    }

    /** 语音在线路上是一个音频媒体项。Kizuna 标准媒体项没有时长，时长走扩展字段，对端可以忽略。 */
    static Map<String, Object> voicePayload(String mediaId, ImFederationMedia.Image source, int duration)
    {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("items", List.of(Map.of("media_id", mediaId, "mime_type", source.mimeType(), "size", source.size())));
        if (duration >= 1 && duration <= ImMessageContentValidator.MAX_VOICE_DURATION_SECONDS) payload.put(VOICE_DURATION, duration);
        return payload;
    }

    @Transactional(transactionManager = "imTransactionManager", propagation = Propagation.MANDATORY)
    public void appendPollCreation(ImGroupMessage message, long voteId, Map<String, Object> payload)
    {
        Room room = activeRoom(message.getGroupId());
        if (!room.isOwner() || room.isDirect()) throw new ServiceException("只有归属站的跨站群可以发起跨站投票");
        polls.bind(voteId, message.getId());
        queueMessage(room, message, POLL_CREATE, payload, "[投票] " + payload.get("question"), "", null);
    }

    @Transactional(transactionManager = "imTransactionManager", propagation = Propagation.MANDATORY)
    public void appendPollBallot(long groupId, long userId, String address, List<String> options)
    {
        Room room = activeRoom(groupId);
        append(room, userId, POLL_VOTE, UUID.randomUUID().toString(),
                Map.of("poll_id", address, "option_ids", options), "[投票]");
    }

    @Transactional(transactionManager = "imTransactionManager", propagation = Propagation.MANDATORY)
    public void appendPollClose(long groupId, long userId, String address)
    {
        Room room = activeRoom(groupId);
        if (!room.isOwner()) throw new ServiceException("跨站投票由归属站结束");
        append(room, userId, POLL_CLOSE, UUID.randomUUID().toString(), Map.of("poll_id", address), "[投票已截止]");
    }

    public void requireVisiblePoll(long groupId, long messageId, long userId)
    {
        try
        {
            if (requireVisibleMessage(groupId, messageId, userId).getMsgType() != ImMessageContentValidator.VOTE_MESSAGE_TYPE)
                throw new ServiceException("投票卡片不存在");
        }
        catch (ImFederationFailure error)
        {
            throw new ServiceException(error.getMessage());
        }
    }

    @Transactional(transactionManager = "imTransactionManager", propagation = Propagation.MANDATORY)
    public void appendTaskCreation(ImGroupMessage message, ImGroupTask task, List<Long> roster)
    {
        Room room = activeRoom(message.getGroupId());
        if (!room.isOwner() || room.isDirect()) throw new ServiceException("只有归属站可以创建共享群任务");
        List<String> addresses = roster.stream().map(this::mentionAddress).toList();
        if (addresses.stream().anyMatch(Objects::isNull)) throw new ServiceException("任务参与人跨站身份不完整");
        Map<String,Object> payload = new LinkedHashMap<>();
        payload.put("title", task.getTitle());
        payload.put("description", task.getDescription());
        payload.put("members", addresses);
        if (task.getRemindTime() != null)
            payload.put("remind_at",task.getRemindTime().atZone(ZoneId.systemDefault()).toInstant().toEpochMilli());
        queueMessage(room, message, ImFederationCollaboration.TASK, payload, "[群任务] " + task.getTitle(), "", null);
    }

    @Transactional(transactionManager = "imTransactionManager", propagation = Propagation.MANDATORY)
    public void appendTaskChange(Room room, ImGroupTask task, long actor, String action, long joined)
    {
        var card = first(MESSAGE_COLUMNS + """
                 WHERE f.group_id=? AND f.event_type=? AND m.client_msg_id=? AND m.sender_id=?
                   AND m.msg_type=10 AND m.del_flag='0'
                """, this::message, room.groupId(), ImFederationCollaboration.TASK, "task-card-" + task.getId(),
                task.getCreatorId());
        if (card == null) return; // 开启联邦之前的站内任务仍留在本站
        if (card.seq() == null || card.messageId() <= joined) throw new ServiceException("任务尚未同步或不可见");
        append(room,actor,ImFederationCollaboration.TASK_CHANGE,null,
                Map.of("target",card.federationId(),"action",action),"[群任务进度更新]");
    }

    @Transactional(transactionManager = "imTransactionManager", propagation = Propagation.MANDATORY)
    public void appendPin(Room room, long actor, long messageId, boolean pin)
    {
        Message target = messageById(room.groupId(), messageId);
        if (target == null) return; // 站内历史置顶不出站
        if (target.seq() == null) throw new ServiceException("请等待消息同步后再置顶");
        append(room,actor,ImFederationCollaboration.PIN,null,Map.of("target",target.federationId(),"pin",pin),
                pin ? "[置顶消息]" : "[取消置顶]");
    }

    @Transactional(transactionManager = "imTransactionManager", propagation = Propagation.MANDATORY)
    public void appendAnnouncement(Room room, long actor, String name, String value, LocalDateTime version)
    {
        ImGroupMessage message = new ImGroupMessage();
        message.setClientMsgId("notice-" + UUID.randomUUID());
        message.setGroupId(room.groupId());
        message.setSenderId(actor);
        message.setMsgType(ImMessageContentValidator.GROUP_NOTICE_MESSAGE_TYPE);
        message.setContent(ImGroupNoticeContent.encode(json, ImGroupNoticeContent.ACTION_ANNOUNCEMENT_UPDATED,
                actor,name,null,null,value));
        message.setMentionJson("");
        message.setSenderHidden(false);
        message.setDelFlag("0");
        message.setSendTime(version);
        message.setUpdateTime(version);
        messages.insert(message);
        queueMessage(room,message,ImFederationCollaboration.ANNOUNCEMENT,Map.of("content",value),
                value.isEmpty() ? "[公告已清空]" : shorten("[群公告] " + value,2000),"",null);
    }

    private void queueMessage(Room room, ImGroupMessage message, String type, Map<String, Object> payload,
                              String body, String replyTo, String mediaId)
    {
        String txn = "lxq-message-" + message.getId();
        jdbc.update("""
                INSERT INTO im_federation_message (message_id,group_id,txn_id,event_type,payload,fallback_text,reply_to,media_id)
                VALUES (?,?,?,?,?,?,?,?)
                """, message.getId(), room.groupId(), txn, type, encoded(payload), body, replyTo, mediaId);
        append(room, message.getSenderId(), type, txn, payload, body);
    }

    ImFederationMedia.Download downloadMedia(String id)
    {
        if (id.startsWith("emoji-") || id.startsWith("sticker-"))
            return required(ImFederationFaces.download(id), "联邦表情不存在");
        String source = avatarOrReactionSource(id);
        if (source != null)
        {
            ImFederationMedia.Download image = media.read(source);
            if (image == null || !image.mimeType().startsWith("image/")) throw ImFederationFailure.missing("联邦媒体不存在");
            return image;
        }
        if (id.startsWith("lxq-doc-"))
        {
            var file = first("""
                    SELECT m.id,m.sender_id,m.content FROM im_federation_message f
                      JOIN im_group_message m ON m.id=f.message_id AND m.group_id=f.group_id
                     WHERE f.media_id=? AND f.event_type=? AND m.msg_type=9 AND m.del_flag='0' AND m.sender_id<?
                    """, (r,i) -> attachments.publishedGroupFile(r.getLong(1), r.getLong(2),
                    parsed(r.getString(3)).path("attachmentId").asText()), id, MEDIA, SHADOW_USER_START);
            if (file == null) throw ImFederationFailure.missing("跨站文件不存在");
            return new ImFederationMedia.Download(file.mediaType(), file.content());
        }
        if (!id.startsWith("lxq-")) throw ImFederationFailure.missing("联邦媒体不存在");
        java.util.regex.Matcher galleryPart = GALLERY_MEDIA_ID.matcher(id);
        boolean isGalleryPart = galleryPart.matches();
        String baseId = isGalleryPart ? galleryPart.group(1) : id;
        LocalMedia local = first("""
                SELECT g.msg_type, g.content FROM im_group_message g JOIN im_federation_message f ON f.message_id=g.id
                 WHERE f.media_id=? AND g.msg_type IN (2,3,6) AND g.del_flag='0' AND g.sender_id<? AND f.event_type IN (?,?)
                """, (r, i) -> new LocalMedia(r.getInt(1), parsed(r.getString(2))), baseId, SHADOW_USER_START, MEDIA, STICKER);
        if (local == null) throw ImFederationFailure.missing("联邦媒体不存在");
        JsonNode content = local.content();
        if (isGalleryPart) content = content.path("images").path(Integer.parseInt(galleryPart.group(2)) - 1);
        // 语音按扩展名声明为音频，避免同一个 webm 容器被当作视频提供给对端。
        ImFederationMedia.Download download = local.messageType() == ImMessageContentValidator.VOICE_MESSAGE_TYPE
                ? media.readAudio(content.path("url").asText()) : media.read(content.path("url").asText());
        return required(download, "联邦媒体不存在");
    }

    private record LocalMedia(int messageType, JsonNode content) {}

    private String avatarOrReactionSource(String id)
    {
        if (id.startsWith(ImFederatedBot.AVATAR_PREFIX))
        {
            int start = ImFederatedBot.AVATAR_PREFIX.length();
            int separator = id.indexOf('-', start);
            if (separator <= start) throw ImFederationFailure.missing("联邦头像不存在");
            ImFederatedBot bot = requireBot(ImFederatedBot.PREFIX + id.substring(start, separator));
            if (bot.avatar() == null || !id.equals(bot.avatarId())) throw ImFederationFailure.missing("联邦头像不存在");
            return bot.avatar();
        }
        if (id.startsWith("avatar-"))
        {
            int separator = id.indexOf('-', 7);
            if (separator < 0) throw ImFederationFailure.missing("联邦头像不存在");
            long userId = positiveId(id.substring(7, separator));
            String raw = first("SELECT avatar FROM sys_user WHERE user_id=? AND status='0' AND del_flag='0'",
                    (r, i) -> r.getString(1), userId);
            String url = localAvatarPath(raw);
            if (url == null || !id.equals(avatarId(userId, url))) throw ImFederationFailure.missing("联邦头像不存在");
            return url;
        }
        if (!id.startsWith("react-")) return null;
        return required(first("""
                SELECT r.media_url FROM im_federation_reaction r
                  JOIN im_group_message m ON m.id=r.message_id
                 WHERE r.media_id=? AND r.user_id<? AND m.del_flag='0' AND m.msg_type<>4
                 LIMIT 1
                """, (r, i) -> r.getString(1), id, SHADOW_USER_START), "联邦回应图片不存在");
    }

    @Transactional(transactionManager = "imTransactionManager")
    public ImGroupMessageVO editLocal(long groupId, long messageId, long userId, String newText)
    {
        lockGroup(groupId);
        Room room = activeRoom(groupId);
        ImGroupMessage local = requireVisibleMessage(groupId, messageId, userId);
        Message record = confirmedMessage(groupId, messageId);
        if (local.getSenderId() != userId) throw ImFederationFailure.forbidden("只能编辑自己发送的消息");
        boolean faceMessage = MEDIA.equals(record.type()) && (local.getMsgType() == ImMessageContentValidator.TEXT_MESSAGE_TYPE
                || local.getMsgType() == ImMessageContentValidator.QUOTED_MESSAGE_TYPE);
        if ((!TEXT.equals(record.type()) && !faceMessage) || record.redacted()) throw ImFederationFailure.conflict("该消息无法编辑");
        String text = normalizeEdit(newText);
        if (text.equals(faceMessage ? record.fallback() : record.content().path("body").asText())) return messageView(local);
        Map<String, Object> payload = new LinkedHashMap<>();
        if (!faceMessage || !ImFederationFaces.attach(text, payload, domain)) payload.put("body", text);
        if (!record.replyTo().isEmpty())
        {
            payload.put("reply_to", record.replyTo());
            if (record.content().has("lxq_reply_media"))
                payload.put("lxq_reply_media", record.content().path("lxq_reply_media"));
        }
        editText(room, record, text, json.valueToTree(payload));
        append(room, userId, EDIT, UUID.randomUUID().toString(),
                Map.of("target", record.federationId(), "content", payload, "fallback_text", text), text);
        return publishMessageUpdate(messageId);
    }

    @Transactional(transactionManager = "imTransactionManager")
    Map<String, Object> applyEdit(long groupId, String address, JsonNode request)
    {
        lockGroup(groupId);
        Room room = activeOrArchivedRoom(groupId);
        requiredText(request, "edit_federation_id");
        String sender = requiredText(request, "sender_federation_id");
        Message record = required(messageByAddress(groupId, address), "编辑目标不存在");
        if (record.redacted()) throw ImFederationFailure.conflict("该消息已撤回");
        if (ImFederationCollaboration.TYPES.contains(record.type())
                || (MEDIA.equals(record.type()) && record.content().path("items").path(0)
                .path("media_id").asText().startsWith("lxq-doc-")))
            throw ImFederationFailure.conflict("协作消息和文件不支持编辑");
        if (POLL_CREATE.equals(record.type()))
        {
            if (!request.path("content").path("tally").isArray())
                throw ImFederationFailure.invalid("跨站投票结果格式不合法");
            polls.applyResult(groupId, record.messageId(), sequence(request), sender, request.path("content"));
            return messageResponse(record);
        }
        if (CARD_CREATE.equals(record.type())) return applyCard(room, record, sender, request);
        if (resolveUser(sender) != record.senderId()) throw ImFederationFailure.forbidden("只能编辑自己发送的消息");
        long seq = sequence(request);
        if (seq <= record.editSeq()) return messageResponse(record);
        if (isShadowId(record.senderId()))
        {
            JsonNode content = request.path("content");
            String fallback = normalizeEdit(requiredText(request, "fallback_text"));
            if (!content.isObject()) throw ImFederationFailure.invalid("编辑内容须为 JSON 对象");
            if (TEXT.equals(record.type()))
            {
                editText(room, record, normalizeEdit(content.path("body").asText(fallback)), content);
            }
            else if (MEDIA.equals(record.type()) || STICKER.equals(record.type()))
            {
                editMedia(room, record, content, fallback);
            }
            else
            {
                updateEditedContent(record, ImMessageContentValidator.TEXT_MESSAGE_TYPE, fallback, "", content, fallback);
            }
        }
        jdbc.update("UPDATE im_federation_message SET edit_seq=? WHERE message_id=?", seq, record.messageId());
        publishMessageUpdate(record.messageId());
        return messageResponse(required(messageById(groupId, record.messageId()), "编辑目标不存在"));
    }

    /** 边车用带 result 的整张卡片替换原内容。这不是用户编辑，不标记“已编辑”。 */
    private Map<String, Object> applyCard(Room room, Message record, String sender, JsonNode request)
    {
        if (resolveCardSender(room, sender) != record.senderId()) throw ImFederationFailure.forbidden("只能更新自己发送的卡片");
        long seq = sequence(request);
        if (seq <= record.editSeq()) return messageResponse(record);
        JsonNode card = request.path("content");
        if (!card.isObject()) throw ImFederationFailure.invalid("卡片内容须为 JSON 对象");
        String fallback = shorten(requiredText(request, "fallback_text"), 2000);
        String prevMediaId = record.content().path("image").path("media_id").asText("");
        String nextMediaId = card.path("image").path("media_id").asText("");
        String savedUrl = (!prevMediaId.isEmpty() && prevMediaId.equals(nextMediaId))
                ? record.content().path("image").path("url").asText("") : "";
        localizeCardImage(card, savedUrl);
        jdbc.update("UPDATE im_federation_message SET payload=?,fallback_text=?,edit_seq=? WHERE message_id=?",
                encoded(card), fallback, seq, record.messageId());
        publishMessageUpdate(record.messageId());
        return messageResponse(required(messageById(record.groupId(), record.messageId()), "卡片不存在"));
    }

    /** 卡片可能由本站的群机器人署名，它的地址不是数字用户 ID。 */
    private long resolveCardSender(Room room, String address)
    {
        if (address.equals(ImFederatedBot.localId(room.federationRoomId()) + "@" + domain)) return ImGroupBotService.BOT_USER_ID;
        return resolveUser(address);
    }

    /** 边车签名的图片地址会过期，存成本站地址；取不到时去掉地址，组件不显示图片。 */
    private void localizeCardImage(JsonNode card, String saved)
    {
        if (!(card.path("image") instanceof com.fasterxml.jackson.databind.node.ObjectNode image)) return;
        String mediaId = image.path("media_id").asText("").trim();
        if (mediaId.isEmpty())
        {
            image.remove("url");
            return;
        }
        String url = saved.isEmpty() ? media.importAvatarById(mediaId) : saved;
        if (url == null) image.remove("url");
        else image.put("url", url);
    }

    private ImGroupMessageVO.FederationCard cardView(Message message)
    {
        JsonNode card = message.content();
        String bot = message.senderFederationId();
        if (bot == null) bot = (ImGroupBotService.isBotUserId(message.senderId())
                ? ImFederatedBot.localId(activeOrArchivedRoom(message.groupId()).federationRoomId())
                : Long.toString(message.senderId())) + "@" + domain;
        java.util.Set<String> addresses = new java.util.LinkedHashSet<>();
        addresses.add(bot);
        addresses.add(card.path("requested_by").asText(""));
        addresses.add(card.path("image").path("user").asText(""));
        card.path("blocks").forEach(block -> addresses.add(block.path("from").asText("")));
        addresses.add(card.path("result").path("answered_by").asText(""));
        Map<String, ImGroupMessageVO.CardPerson> people = new LinkedHashMap<>();
        for (String address : addresses)
        {
            ImGroupMessageVO.CardPerson person = cardPerson(message.groupId(), address);
            if (person != null) people.put(address, person);
        }
        return new ImGroupMessageVO.FederationCard(card, bot, message.fallback(), people);
    }

    /** 本站查不到的人不列出，组件会改为显示联邦地址。 */
    private ImGroupMessageVO.CardPerson cardPerson(long groupId, String address)
    {
        int at = address.indexOf('@');
        if (at <= 0) return null;
        if (!domain.equals(address.substring(at + 1)))
        {
            Shadow shadow = shadowByAddress(address);
            return shadow == null ? null : new ImGroupMessageVO.CardPerson(shadow.name(), shadow.avatar());
        }
        String localId = address.substring(0, at);
        if (localId.startsWith(ImFederatedBot.PREFIX))
        {
            Room room = findRoom(groupId);
            ImFederatedBot bot = activeBot(room);
            if (bot == null) bot = historicalBot(room);
            return bot == null ? null : new ImGroupMessageVO.CardPerson(bot.name(), bot.avatar());
        }
        if (!localId.matches("[1-9][0-9]{0,18}")) return null;
        long parsedUserId;
        try
        {
            parsedUserId = Long.parseLong(localId);
        }
        catch (NumberFormatException ignored)
        {
            return null;
        }
        return first("SELECT COALESCE(NULLIF(nick_name,''),user_name) AS name,avatar FROM sys_user WHERE user_id=?",
                (r, i) -> new ImGroupMessageVO.CardPerson(r.getString("name"), localAvatarPath(r.getString("avatar"))),
                parsedUserId);
    }

    /** 用户在卡片上答复。结果由边车确认后经 applyCard 写回，这里不改卡片。 */
    @Transactional(transactionManager = "imTransactionManager")
    public void answerCard(long groupId, long messageId, long userId, String action, Map<String, Object> values)
    {
        if (!"approve".equals(action) && !"reject".equals(action)) throw ImFederationFailure.invalid("答复无效");
        lockGroup(groupId);
        Room room = activeRoom(groupId);
        Message record = visibleCard(groupId, messageId, userId);
        checkCardAnswer(record.content(), userId + "@" + domain, domain, isSiteAdmin(userId), Instant.now());
        Map<String, Object> answer = new LinkedHashMap<>();
        answer.put("card_id", record.federationId());
        answer.put("action", action);
        if ("approve".equals(action) && values != null && !values.isEmpty()) answer.put("values", values);
        append(room, userId, CARD_ANSWER, UUID.randomUUID().toString(), answer,
                shorten(CARD_PREFIX + "答复了：" + record.content().path("title").asText(), 2000));
    }

    /** 撤回与收回由边车核对权限，这里只确认房间活跃且用户看得到这张卡片。 */
    public String cardAddress(long groupId, long messageId, long userId)
    {
        activeRoom(groupId);
        return visibleCard(groupId, messageId, userId).federationId();
    }

    private Message visibleCard(long groupId, long messageId, long userId)
    {
        requireVisibleMessage(groupId, messageId, userId);
        Message record = confirmedMessage(groupId, messageId);
        if (!CARD_CREATE.equals(record.type()) || record.redacted()) throw ImFederationFailure.missing("卡片不存在");
        return record;
    }

    static void checkCardAnswer(JsonNode card, String actor, String domain, boolean siteAdmin, Instant now)
    {
        Instant expires;
        try { expires = Instant.parse(card.path("expires_at").asText()); }
        catch (java.time.format.DateTimeParseException invalid) { expires = Instant.EPOCH; }
        if (card.path("version").asInt() != CARD_VERSION || card.path("result").isObject() || !now.isBefore(expires))
            throw ImFederationFailure.conflict("这张卡片已经处理过，或者过期了");
        for (JsonNode user : card.path("answerers").path("users"))
        {
            if (actor.equals(user.asText())) return;
        }
        if (siteAdmin && domain.equals(card.path("answerers").path("site_admin").asText())) return;
        throw ImFederationFailure.forbidden("这张卡片不归你处理");
    }

    private boolean isSiteAdmin(long userId)
    {
        if (isShadowId(userId)) return false;
        if (com.lxq.common.core.constant.UserConstants.isAdmin(userId)) return true;
        Integer roles = jdbc.queryForObject("""
                SELECT COUNT(*) FROM sys_user_role ur JOIN sys_role r ON r.role_id=ur.role_id
                 WHERE ur.user_id=? AND r.role_key='admin' AND r.status='0' AND r.del_flag='0'
                """, Integer.class, userId);
        return roles != null && roles > 0;
    }

    /** 按本站角色生成可跨站同步的自定义身份徽标（超管 + 各业务管理角色，跳过普通角色）。 */
    public List<ImSiteBadge> localSiteBadges(long userId)
    {
        if (userId <= 0 || isShadowId(userId)) return List.of();
        return localSiteBadgesByUsers(List.of(userId)).getOrDefault(userId, List.of());
    }

    public Map<Long, List<ImSiteBadge>> localSiteBadgesByUsers(Collection<Long> userIds)
    {
        if (userIds == null || userIds.isEmpty()) return Map.of();
        List<Long> valid = userIds.stream()
                .filter(id -> id != null && id > 0 && !isShadowId(id))
                .distinct()
                .toList();
        if (valid.isEmpty()) return Map.of();
        Map<Long, List<ImSiteBadge>> rawByUser = new LinkedHashMap<>();
        for (Long id : valid)
        {
            if (com.lxq.common.core.constant.UserConstants.isAdmin(id))
            {
                rawByUser.computeIfAbsent(id, k -> new ArrayList<>()).add(new ImSiteBadge("超管", "accent"));
            }
        }
        String placeholders = String.join(",", Collections.nCopies(valid.size(), "?"));
        jdbc.query("""
                SELECT ur.user_id, r.role_key, r.role_name
                  FROM sys_user_role ur
                  JOIN sys_role r ON r.role_id = ur.role_id
                 WHERE ur.user_id IN (""" + placeholders + """
                )
                   AND r.status = '0' AND r.del_flag = '0'
                 ORDER BY r.role_sort ASC, r.role_id ASC
                """, (r) -> {
            long uid = r.getLong("user_id");
            String key = Objects.toString(r.getString("role_key"), "").strip().toLowerCase(Locale.ROOT);
            String name = Objects.toString(r.getString("role_name"), "").strip();
            if ("admin".equals(key))
            {
                rawByUser.computeIfAbsent(uid, k -> new ArrayList<>()).add(new ImSiteBadge("超管", "accent"));
            }
            else if (!key.isEmpty() && !ORDINARY_ROLE_KEYS.contains(key) && !name.isEmpty())
            {
                rawByUser.computeIfAbsent(uid, k -> new ArrayList<>()).add(new ImSiteBadge(name, "neutral"));
            }
        }, valid.toArray());
        if (rawByUser.isEmpty()) return Map.of();
        Map<Long, List<ImSiteBadge>> result = new LinkedHashMap<>(rawByUser.size());
        rawByUser.forEach((uid, list) -> {
            List<ImSiteBadge> clean = ImSiteBadge.normalize(list);
            if (!clean.isEmpty()) result.put(uid, clean);
        });
        return result;
    }

    private void editText(Room room, Message record, String text, JsonNode wireContent)
    {
        ImGroupMessage local = required(messages.selectById(record.messageId()), "编辑目标不存在");
        int type = ImMessageContentValidator.TEXT_MESSAGE_TYPE;
        String content = text;
        if (local.getMsgType() == ImMessageContentValidator.QUOTED_MESSAGE_TYPE)
        {
            JsonNode quote = parsed(local.getContent());
            if (quote instanceof com.fasterxml.jackson.databind.node.ObjectNode object)
            {
                String updated = encoded(object.put("text", text));
                if (updated.length() <= ImMessageContentValidator.MAX_CONTENT_LENGTH)
                {
                    content = updated;
                    type = ImMessageContentValidator.QUOTED_MESSAGE_TYPE;
                }
            }
        }
        List<ImMentionVO> mentions = room.isDirect() ? List.of() : resolveFederatedMentions(record.groupId(), record.senderId(), text);
        updateEditedContent(record, type, content, ImMentionCodec.write(mentions), wireContent, text);
        if (!mentions.isEmpty())
        {
            markUnreadMentionsForMessage(record.groupId(), record.messageId(), record.senderId(), mentions);
        }
    }

    private void editMedia(Room room, Message record, JsonNode content, String fallback)
    {
        ImportedMedia imported = importMessageMedia(record.type(), content);
        if (imported != null)
        {
            // 语音的正文是转写或说明，其中的 @ 不按提及处理。
            String caption = imported.messageType() == ImMessageContentValidator.VOICE_MESSAGE_TYPE
                    ? "" : content.path("caption").asText("");
            List<ImMentionVO> mentions = !room.isDirect() && !caption.isBlank()
                    ? resolveFederatedMentions(record.groupId(), record.senderId(), caption)
                    : List.of();
            updateEditedContent(record, imported.messageType(), imported.content(),
                    ImMentionCodec.write(mentions), content, fallback);
            if (!mentions.isEmpty())
            {
                markUnreadMentionsForMessage(record.groupId(), record.messageId(), record.senderId(), mentions);
            }
            return;
        }
        ImGroupMessage previous = required(messages.selectById(record.messageId()), "编辑目标不存在");
        JsonNode prior = parsed(previous.getContent());
        if ((previous.getMsgType() == ImMessageContentValidator.IMAGE_MESSAGE_TYPE
                || previous.getMsgType() == ImMessageContentValidator.VIDEO_MESSAGE_TYPE
                || previous.getMsgType() == ImMessageContentValidator.VOICE_MESSAGE_TYPE)
                && prior instanceof ObjectNode object)
        {
            boolean spoken = previous.getMsgType() == ImMessageContentValidator.VOICE_MESSAGE_TYPE;
            String caption = shorten(content.path("caption").asText(""), spoken ? 2000 : 300);
            List<ImMentionVO> mentions = !spoken && !room.isDirect() && !caption.isBlank()
                    ? resolveFederatedMentions(record.groupId(), record.senderId(), caption)
                    : List.of();
            updateEditedContent(record, previous.getMsgType(), encoded(withEditedMediaCaption(object, caption)),
                    ImMentionCodec.write(mentions), content, fallback);
            if (!mentions.isEmpty())
            {
                markUnreadMentionsForMessage(record.groupId(), record.messageId(), record.senderId(), mentions);
            }
        }
        else
        {
            List<ImMentionVO> mentions = room.isDirect() ? List.of()
                    : resolveFederatedMentions(record.groupId(), record.senderId(), fallback);
            updateEditedContent(record, ImMessageContentValidator.TEXT_MESSAGE_TYPE, fallback,
                    ImMentionCodec.write(mentions), content, fallback);
            if (!mentions.isEmpty())
            {
                markUnreadMentionsForMessage(record.groupId(), record.messageId(), record.senderId(), mentions);
            }
        }
    }

    static ObjectNode withEditedMediaCaption(ObjectNode media, String caption)
    {
        return media.deepCopy().put("caption", caption);
    }

    private void updateEditedContent(Message message, int type, String content, String mentionJson, JsonNode payload, String fallback)
    {
        jdbc.update("UPDATE im_group_message SET msg_type=?,content=?,mention_json=?,update_time=CURRENT_TIMESTAMP(3) WHERE id=?",
                type, content, mentionJson == null ? "" : mentionJson, message.messageId());
        jdbc.update("UPDATE im_federation_message SET edited=TRUE,payload=?,fallback_text=? WHERE message_id=?",
                encoded(payload), fallback, message.messageId());
    }

    private static String normalizeEdit(String text)
    {
        if (text == null || text.isBlank() || text.length() > ImMessageContentValidator.MAX_CONTENT_LENGTH || text.indexOf('\0') >= 0)
            throw ImFederationFailure.invalid("请填写 1–2000 字的消息正文");
        return text.strip();
    }

    @Transactional(transactionManager = "imTransactionManager")
    public ImGroupMessageVO reactLocal(long groupId, long messageId, long userId, String emoji, boolean active,
                                         String imageUrl, String alt)
    {
        lockGroup(groupId);
        Room room = activeRoom(groupId);
        ImGroupMessage local = requireVisibleMessage(groupId, messageId, userId);
        Message record = confirmedMessage(groupId, messageId);
        if (record.redacted()) throw ImFederationFailure.conflict("该消息已撤回");
        String url = imageUrl == null ? "" : imageUrl.strip();
        if (imageUrl != null && (url.isEmpty() || url.length() > 512))
            throw ImFederationFailure.invalid("回应图片地址无效");
        String mediaId = url.isEmpty() ? null : "react-" + UUID.nameUUIDFromBytes((domain + "\n" + url).getBytes(StandardCharsets.UTF_8));
        String value = mediaId == null ? normalizeEmoji(emoji) : ":" + mediaId + ":";
        ReactionState previous = reactionState(messageId, userId, value);
        if ((previous != null && previous.active()) == active) return messageView(local);
        ReactionImage image;
        if (!active) image = previous.image();
        else if (mediaId != null) image = localReactionImage(userId, url, mediaId, alt);
        else image = existingReactionImage(messageId, value);
        writeReaction(messageId, userId, value, active, 0L, image);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("target", record.federationId());
        payload.put("emoji", value);
        payload.put("action", active ? "add" : "remove");
        if (active && image != null) payload.put("media", image.wire(false));
        append(room, userId, REACTION, UUID.randomUUID().toString(), payload, "[消息回应]");
        return publishMessageUpdate(messageId);
    }

    private ReactionImage localReactionImage(long userId, String url, String mediaId, String alt)
    {
        boolean builtIn = url.matches("/file/statics/stickers/[A-Za-z0-9_-]+\\.png");
        if (!builtIn && stickerFavorites.countByUserAndUrl(userId, url) == 0)
            throw ImFederationFailure.forbidden("只能使用内置表情或自己收藏的表情回应");
        ImFederationMedia.Image file = media.inspect(url);
        if (file == null || !file.mimeType().startsWith("image/"))
            throw ImFederationFailure.invalid("回应图片无效");
        return new ReactionImage(mediaId, url, file.mimeType(), reactionAlt(alt), null, null);
    }

    @Transactional(transactionManager = "imTransactionManager")
    Map<String, Object> applyReaction(long groupId, String address, JsonNode request)
    {
        lockGroup(groupId);
        activeOrArchivedRoom(groupId);
        requiredText(request, "event_federation_id");
        String sender = requiredText(request, "sender_federation_id");
        long userId = resolveUser(sender);
        String emoji = normalizeEmoji(requiredText(request, "emoji"));
        Message record = required(messageByAddress(groupId, address), "回应目标不存在");
        if (record.redacted()) throw ImFederationFailure.conflict("该消息已撤回");
        long seq = sequence(request);
        String action = requiredText(request, "action");
        if (!List.of("add", "remove").contains(action)) throw ImFederationFailure.invalid("未知回应操作");
        ReactionState state = reactionState(record.messageId(), userId, emoji);
        if (isShadowId(userId) && (state == null || seq > state.seq()))
        {
            boolean active = "add".equals(action);
            ReactionImage previous = state == null ? null : state.image();
            ReactionImage image = active
                    ? incomingReactionImage(record.messageId(), emoji, request.path("media"), previous)
                    : previous;
            writeReaction(record.messageId(), userId, emoji, active, seq, image);
            state = new ReactionState(active, seq, image);
            publishMessageUpdate(record.messageId());
        }
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("message_federation_id", address);
        response.put("sender_federation_id", sender);
        response.put("emoji", emoji);
        response.put("active", state != null && state.active());
        if (state != null && state.active() && state.image() != null) response.put("media", state.image().wire(true));
        return response;
    }

    private ReactionImage incomingReactionImage(long messageId, String emoji, JsonNode payload, ReactionImage previous)
    {
        if (!payload.isObject()) return existingReactionImage(messageId, emoji);
        String id = payload.path("media_id").asText();
        if (!USER_ADDRESS.matcher(id).matches() || !payload.path("mime_type").asText().startsWith("image/")) return null;
        if (previous != null && id.equals(previous.id()) && media.inspect(previous.url()) != null) return previous;
        ImFederationMedia.Imported image = media.importImage(payload, Duration.ofSeconds(4));
        if (image == null) return null;
        return new ReactionImage(id, image.url(), image.mimeType(), reactionAlt(payload.path("alt").asText()), image.width(), image.height());
    }

    private static String reactionAlt(String alt)
    {
        if (alt == null) return "图片回应";
        String clean = alt.replaceAll("\\p{Cc}", "").strip();
        return clean.isEmpty() ? "图片回应" : shorten(clean, 160);
    }

    private record ReactionState(boolean active, long seq, ReactionImage image) {}

    private record ReactionImage(String id, String url, String mimeType, String alt, Integer width, Integer height)
    {
        Map<String, Object> wire(boolean includeUrl)
        {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("media_id", id);
            payload.put("mime_type", mimeType);
            payload.put("alt", alt);
            if (width != null && width > 0) payload.put("width", width);
            if (height != null && height > 0) payload.put("height", height);
            if (includeUrl) payload.put("url", url);
            return payload;
        }

        ImGroupMessageVO.ReactionMedia view()
        {
            return new ImGroupMessageVO.ReactionMedia(url, mimeType, alt, width, height);
        }
    }

    private static ReactionImage reactionImage(ResultSet row) throws SQLException
    {
        String id = row.getString("media_id");
        if (id == null) return null;
        return new ReactionImage(id, row.getString("media_url"), row.getString("media_mime_type"),
                row.getString("media_alt"), row.getObject("media_width", Integer.class), row.getObject("media_height", Integer.class));
    }

    private ReactionState reactionState(long messageId, long userId, String emoji)
    {
        return first("SELECT * FROM im_federation_reaction WHERE message_id=? AND user_id=? AND emoji=?",
                (r, i) -> new ReactionState(r.getBoolean("active"), r.getLong("seq"), reactionImage(r)), messageId, userId, emoji);
    }

    private ReactionImage existingReactionImage(long messageId, String emoji)
    {
        return first("""
                SELECT * FROM im_federation_reaction WHERE message_id=? AND emoji=? AND active=TRUE AND media_id IS NOT NULL
                 ORDER BY seq DESC,user_id LIMIT 1
                """, (r, i) -> reactionImage(r), messageId, emoji);
    }

    private void writeReaction(long messageId, long userId, String emoji, boolean active, long seq, ReactionImage image)
    {
        // 调用方持有群锁，只有新的远端序号或本地操作可以覆盖该行。
        jdbc.update("""
                INSERT INTO im_federation_reaction(message_id,user_id,emoji,active,seq,media_id,media_url,
                    media_mime_type,media_alt,media_width,media_height) VALUES (?,?,?,?,?,?,?,?,?,?,?)
                ON DUPLICATE KEY UPDATE active=VALUES(active), seq=GREATEST(seq,VALUES(seq)),
                    media_id=VALUES(media_id), media_url=VALUES(media_url), media_mime_type=VALUES(media_mime_type),
                    media_alt=VALUES(media_alt), media_width=VALUES(media_width), media_height=VALUES(media_height)
                """, messageId, userId, emoji, active, seq,
                image == null ? null : image.id(), image == null ? null : image.url(), image == null ? null : image.mimeType(),
                image == null ? null : image.alt(), image == null ? null : image.width(), image == null ? null : image.height());
    }

    private List<ImGroupMessageVO.Reaction> reactions(long messageId)
    {
        return jdbc.query("SELECT * FROM im_federation_reaction WHERE message_id=? AND active=TRUE ORDER BY emoji,seq DESC,user_id",
                r -> {
                    Map<String, List<String>> users = new LinkedHashMap<>();
                    Map<String, ImGroupMessageVO.ReactionMedia> images = new LinkedHashMap<>();
                    while (r.next())
                    {
                        String key = r.getString("emoji");
                        users.computeIfAbsent(key, ignored -> new ArrayList<>()).add(r.getString("user_id"));
                        ReactionImage image = reactionImage(r);
                        if (image != null) images.putIfAbsent(key, image.view());
                    }
                    return users.entrySet().stream()
                            .map(entry -> new ImGroupMessageVO.Reaction(entry.getKey(), entry.getValue(), images.get(entry.getKey())))
                            .toList();
                }, messageId);
    }

    private ImGroupMessage requireVisibleMessage(long groupId, long messageId, long userId)
    {
        if (isShadowId(userId)) throw ImFederationFailure.shadowForbidden();
        ImGroupMember member = members.selectMember(groupId, userId);
        if (member == null || !ImGroupMember.STATUS_ACTIVE.equals(member.getStatus()))
            throw ImFederationFailure.forbidden("你不在该会话中");
        return required(messages.selectVisibleMessage(groupId, messageId, userId, member.getJoinMessageId()), "消息不存在");
    }

    private Message confirmedMessage(long groupId, long messageId)
    {
        Message record = required(messageById(groupId, messageId), "联邦消息不存在");
        if (record.federationId() == null) throw ImFederationFailure.conflict("消息尚未完成联邦确认");
        return record;
    }

    private static String normalizeEmoji(String emoji)
    {
        if (emoji == null || emoji.isBlank() || emoji.codePointCount(0, emoji.length()) > 64
                || emoji.codePoints().anyMatch(Character::isISOControl))
            throw ImFederationFailure.invalid("消息回应无效");
        return emoji.strip();
    }

    private ImGroupMessageVO publishMessageUpdate(long messageId)
    {
        ImGroupMessage message = required(messages.selectById(messageId), "消息不存在");
        long groupId = message.getGroupId();
        ImGroupMessageVO view = messageView(message);
        ImGroupEventVO event = new ImGroupEventVO();
        event.setAction(ImGroupEventVO.ACTION_MESSAGE_UPDATED);
        event.setGroupId(groupId);
        event.setMessageId(messageId);
        event.setUpdatedMessage(view);
        event.setTime(LocalDateTime.now());
        List<Long> recipients = messages.selectVisibleMemberIds(groupId, messageId).stream().filter(id -> !isShadowId(id)).toList();
        events.publishEvent(new ImGroupActionEvent(event, recipients));
        return view;
    }

    private ImGroupMessageVO messageView(ImGroupMessage message)
    {
        ImGroupMessageVO view = ImGroupMessageVO.from(message);
        decorateMessage(view);
        return view;
    }

    @Transactional(transactionManager = "imTransactionManager", propagation = Propagation.MANDATORY)
    public boolean appendRedaction(ImGroupMessage message)
    {
        Room room = findRoom(message.getGroupId());
        if (room == null || room.isClosedOwner()) return false;
        if (room.archived()) throw new ServiceException("跨站群已归档");
        Message target = messageById(message.getGroupId(), message.getId());
        if (target == null) return false;
        if (target.federationId() == null) throw new ServiceException("消息尚未完成跨站确认");
        String txn = "lxq-redact-" + message.getId();
        if (outboxTxn(room.groupId(), "kizuna.message.redact", txn) == null)
        {
            append(room, message.getSenderId(), "kizuna.message.redact", txn,
                    Map.of("target", target.federationId()), "[消息已撤回]");
        }
        return true;
    }

    @Transactional(transactionManager = "imTransactionManager", propagation = Propagation.MANDATORY)
    public void appendMembers(Long groupId, Long actorId, Collection<Long> userIds, boolean leaving)
    {
        Room room = findRoom(groupId);
        if (room == null || room.archived()) return;
        for (long userId : userIds)
        {
            if (isShadowId(userId)) continue;
            if (leaving || userId == actorId)
            {
                append(room, actorId, leaving ? "kizuna.member.leave" : "kizuna.member.join", null,
                        Map.of("target_local_user_id", Long.toString(userId), "role", "member"),
                        leaving ? "[成员已退出]" : "[成员已加入]");
            }
            else
            {
                appendInvite(room, actorId, userId + "@" + domain, UUID.randomUUID().toString());
            }
        }
    }

    @Transactional(transactionManager = "imTransactionManager", propagation = Propagation.MANDATORY)
    public void appendGovernance(Long groupId, Long actorId, Long targetId, String action, Integer role)
    {
        appendGovernance(groupId, actorId, targetId, action, role, null, null);
    }

    @Transactional(transactionManager = "imTransactionManager", propagation = Propagation.MANDATORY)
    public void appendGovernance(Long groupId, Long actorId, Long targetId, String action, Integer role,
                                 LocalDateTime until, String reason)
    {
        Room room = findRoom(groupId);
        if (room == null || room.archived() || room.isDirect() || !room.isOwner()) return;
        Shadow shadow = isShadowId(targetId) ? shadowById(targetId) : null;
        if (isShadowId(targetId) && shadow == null) return;
        String target = shadow == null ? targetId + "@" + domain : shadow.address();
        String type;
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("target", target);
        switch (action)
        {
            case "kick" -> type = "kizuna.member.kick";
            case "role" -> {
                type = "kizuna.member.role";
                payload.put("role", role == ImGroupMember.ROLE_ADMIN ? "admin" : "member");
            }
            case "mute", "unmute" -> {
                type = "kizuna.member.mute";
                payload.put("muted", "mute".equals(action));
                if (until != null) payload.put("muted_until", until.atZone(ZoneId.systemDefault()).toInstant().toString());
                if (reason != null) payload.put("reason", reason);
            }
            default -> throw new IllegalArgumentException("未知联邦群治理操作");
        }
        append(room, actorId, type, null, payload, "[群成员设置已变更]");
    }

    @Transactional(transactionManager = "imTransactionManager", propagation = Propagation.MANDATORY)
    public void appendReadReceipt(long groupId, long userId, long joinMessageId, long lastMessageId)
    {
        Room room = findRoom(groupId);
        if (room == null || room.archived() || lastMessageId <= joinMessageId || !preferences.get(userId).shareReadReceipts()) return;
        Message read = first(MESSAGE_COLUMNS + """
                WHERE f.group_id=? AND f.message_id>? AND f.message_id<=? AND f.seq IS NOT NULL
                ORDER BY f.seq DESC LIMIT 1
                """, this::message, groupId, joinMessageId, lastMessageId);
        if (read == null) return;
        String txn = "lxq-read-" + userId + "-" + read.seq();
        if (outboxTxn(groupId, READ_ADVANCE, txn) == null)
        {
            append(room, userId, READ_ADVANCE, txn, Map.of("last_read_seq", read.seq(),
                    "last_read_federation_id", read.federationId()), "");
        }
    }

    @Transactional(transactionManager = "imTransactionManager")
    Map<String, Object> applyReadReceipt(long groupId, JsonNode request)
    {
        lockGroup(groupId);
        activeRoom(groupId);
        String address = requiredText(request, "federation_user_id");
        long userId = resolveUser(address);
        if (!isShadowId(userId)) throw ImFederationFailure.invalid("已读回执必须来自远端用户");
        ImGroupMember reader = members.selectMember(groupId, userId);
        if (reader == null || !ImGroupMember.STATUS_ACTIVE.equals(reader.getStatus()))
            throw ImFederationFailure.forbidden("已读用户不属于该联邦会话");
        JsonNode value = request.path("last_read_seq");
        if (!value.isIntegralNumber() || !value.canConvertToLong() || value.asLong() < 1)
            throw ImFederationFailure.invalid("联邦已读水位无效");
        long sequence = value.asLong();
        Long previous = first("SELECT last_read_seq FROM im_federation_read_receipt WHERE group_id=? AND user_id=?",
                (r, i) -> r.getLong(1), groupId, userId);
        long previousSequence = previous == null ? 0L : previous;
        if (sequence > previousSequence)
        {
            String message = first("""
                    SELECT federation_id FROM im_federation_message WHERE group_id=? AND seq=? AND message_id>?
                    """, (r, i) -> r.getString(1), groupId, sequence, reader.getJoinMessageId());
            String claimedId = request.path("last_read_federation_id").asText("");
            if (message == null || !claimedId.isEmpty() && !message.equals(claimedId))
                throw ImFederationFailure.invalid("联邦已读水位未对应会话消息");
            jdbc.update("""
                    INSERT INTO im_federation_read_receipt (group_id,user_id,last_read_seq) VALUES (?,?,?)
                    ON DUPLICATE KEY UPDATE last_read_seq=VALUES(last_read_seq)
                    """, groupId, userId, sequence);
            List<Long> authors = jdbc.queryForList("""
                    SELECT DISTINCT msg.sender_id
                      FROM im_federation_message f JOIN im_group_message msg ON msg.id=f.message_id
                     WHERE f.group_id=? AND f.seq>? AND f.seq<=? AND msg.id>?
                       AND msg.sender_id<?
                    """, Long.class, groupId, previousSequence, sequence, reader.getJoinMessageId(), SHADOW_USER_START);
            if (!authors.isEmpty())
            {
                ImGroupEventVO event = new ImGroupEventVO();
                event.setGroupId(groupId);
                event.setAction(ImGroupEventVO.ACTION_MESSAGES_READ);
                event.setTime(LocalDateTime.now());
                events.publishEvent(new ImGroupActionEvent(event, authors));
            }
        }
        return first("SELECT * FROM im_federation_read_receipt WHERE group_id=? AND user_id=?",
                (r, i) -> Map.of("local_room_id", Long.toString(groupId), "federation_user_id", address,
                        "last_read_seq", r.getLong("last_read_seq"), "updated_at", timestamp(r, "updated_at")), groupId, userId);
    }

    public Map<Long, Long> remoteReadWatermarks(long groupId)
    {
        if (!enabled) return Map.of();
        return jdbc.query("SELECT user_id,last_read_seq FROM im_federation_read_receipt WHERE group_id=?", r -> {
            Map<Long, Long> result = new LinkedHashMap<>();
            while (r.next()) result.put(r.getLong(1), r.getLong(2));
            return result;
        }, groupId);
    }

    public Map<Long, Long> confirmedSequences(long groupId, Collection<Long> messageIds)
    {
        String placeholders = String.join(",", Collections.nCopies(messageIds.size(), "?"));
        List<Long> params = new ArrayList<>();
        params.add(groupId);
        params.addAll(messageIds);
        return jdbc.query("SELECT message_id,seq FROM im_federation_message WHERE group_id=? AND seq IS NOT NULL"
                + " AND message_id IN (" + placeholders + ")", r -> {
            Map<Long, Long> result = new LinkedHashMap<>();
            while (r.next()) result.put(r.getLong(1), r.getLong(2));
            return result;
        }, params.toArray());
    }

    private ImFederatedBot activeBot(Room room)
    {
        if (room == null || !room.isOwner() || room.archived() || room.isDirect()) return null;
        return first("""
                SELECT COALESCE(NULLIF(b.bot_name,''),?) AS bot_name,b.bot_avatar FROM im_group g
                  LEFT JOIN im_group_bot b ON b.group_id=g.id
                 WHERE g.id=? AND g.status='0' AND g.del_flag='0' AND COALESCE(b.enabled,1)=1
                """, (r, i) -> new ImFederatedBot(room.federationRoomId(), r.getString("bot_name"),
                localAvatarPath(r.getString("bot_avatar"))), ImGroupBotService.DEFAULT_BOT_NAME, room.groupId());
    }

    private ImFederatedBot historicalBot(Room room)
    {
        if (room == null || !room.isOwner() || room.isDirect()) return null;
        return first("""
                SELECT COALESCE(NULLIF(b.bot_name,''),?) AS bot_name,b.bot_avatar FROM im_group g
                  LEFT JOIN im_group_bot b ON b.group_id=g.id
                 WHERE g.id=?
                """, (r, i) -> new ImFederatedBot(room.federationRoomId(), r.getString("bot_name"),
                localAvatarPath(r.getString("bot_avatar"))), ImGroupBotService.DEFAULT_BOT_NAME, room.groupId());
    }

    private ImFederatedBot requireBot(String localId)
    {
        String roomAddress = localId.substring(ImFederatedBot.PREFIX.length()) + "@" + domain;
        return required(historicalBot(findRoomByAddress(roomAddress)), "群机器人不存在");
    }

    Map<String, Object> botProfile(String localId)
    {
        return requireBot(localId).profile(media);
    }

    /** 存量房间必须产生真实入群事件，仅改成员查询不会刷新边车已保存的快照。 */
    public List<Long> roomsMissingBot()
    {
        return jdbc.queryForList("""
                SELECT f.group_id FROM im_federation_room f
                  JOIN im_group g ON g.id=f.group_id
                  LEFT JOIN im_group_bot b ON b.group_id=f.group_id
                 WHERE f.role='owner' AND f.kind='group' AND f.archived=FALSE
                   AND g.status='0' AND g.del_flag='0' AND COALESCE(b.enabled,1)=1
                   AND NOT EXISTS (SELECT 1 FROM im_federation_outbox o WHERE o.group_id=f.group_id AND
                          ((o.event_type='kizuna.room.federated' AND o.txn_id=?)
                           OR (o.event_type='kizuna.member.join' AND o.actor_id=?)))
                """, Long.class, BOT_SNAPSHOT_TXN, ImGroupBotService.BOT_USER_ID);
    }

    @Transactional(transactionManager = "imTransactionManager")
    public void ensureBotJoined(long groupId)
    {
        groups.lockGroup(groupId);
        Room room = findRoom(groupId);
        if (activeBot(room) != null && !hasBotRegistration(groupId)) appendBotMembership(room, true);
    }

    private boolean hasBotRegistration(long groupId)
    {
        return first("""
                SELECT 1 FROM im_federation_outbox
                 WHERE group_id=? AND ((event_type='kizuna.room.federated' AND txn_id=?)
                     OR (event_type='kizuna.member.join' AND actor_id=?)) LIMIT 1
                """, (r, i) -> true, groupId, BOT_SNAPSHOT_TXN, ImGroupBotService.BOT_USER_ID) != null;
    }

    /** 配置写入与出站事件共用群锁和事务。停用时退出，不把用户账户或登录权限借给机器人。 */
    @Transactional(transactionManager = "imTransactionManager", propagation = Propagation.MANDATORY)
    public void appendBotChange(long groupId, boolean enabledChanged)
    {
        Room room = findRoom(groupId);
        if (room == null || !room.isOwner() || room.archived() || room.isDirect()) return;
        ImFederatedBot bot = activeBot(room);
        if (bot == null)
        {
            if (enabledChanged && hasBotRegistration(groupId)) appendBotMembership(room, false);
            return;
        }
        if (enabledChanged || !hasBotRegistration(groupId)) appendBotMembership(room, true);
        Map<String, Object> profile = bot.profile(media);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("display_name", bot.name());
        if (profile.containsKey("avatar_media_id")) payload.put("avatar_media_id", profile.get("avatar_media_id"));
        append(room, ImGroupBotService.BOT_USER_ID, "kizuna.user.profile", null, payload, "[群机器人资料已更新]");
    }

    private static final Map<String, Object> BOT_ACCESS = Map.of("join_rule", "invite", "listed", false, "bot_admission", true);
    private static final String BOT_ACCESS_TXN = "lxq-bot-admission-v1";

    /**
     * 边车升级前建立的房间默认不接纳机器人，邀请或加入前先放行，每群一次。
     * 不在启动时统一发送：尚未升级的对端会把这个事件当作聊天文字显示。
     */
    private void admitBots(Room room)
    {
        String type = "kizuna.room.access";
        if (!room.isOwner() || room.isDirect() || outboxTxn(room.groupId(), type, BOT_ACCESS_TXN) != null) return;
        append(room, groups.selectById(room.groupId()).getOwnerId(), type, BOT_ACCESS_TXN, BOT_ACCESS, "[本群允许邀请机器人]");
    }

    private void appendBotMembership(Room room, boolean joining)
    {
        if (joining) admitBots(room);
        append(room, ImGroupBotService.BOT_USER_ID, joining ? "kizuna.member.join" : "kizuna.member.leave", null,
                Map.of("target_local_user_id", ImFederatedBot.localId(room.federationRoomId()), "role", "member"),
                joining ? "[群机器人已加入]" : "[群机器人已退出]");
    }

    Map<String, Object> profile(long userId)
    {
        Map<String, Object> privacy = privacy(userId);
        if (isShadowId(userId))
        {
            Shadow user = required(shadowById(userId), "用户不存在");
            Map<String, Object> info = new LinkedHashMap<>();
            info.put("local_user_id", Long.toString(userId));
            info.put("display_name", user.name());
            info.put("avatar_url", user.avatar());
            info.put("bio", user.bio());
            info.put("is_shadow", true);
            info.put("can_login", false);
            info.put("is_site_admin", false);
            info.put("federation_id", user.address());
            info.put("privacy", privacy);
            List<Map<String, String>> badges = ImSiteBadge.toAdapterList(user.badges());
            if (!badges.isEmpty()) info.put("badges", badges);
            return info;
        }
        return required(first("""
                SELECT user_id, COALESCE(NULLIF(nick_name,''), user_name) AS name, avatar
                  FROM sys_user WHERE user_id=? AND status='0' AND del_flag='0'
                """, (r, i) -> {
            Map<String, Object> info = new LinkedHashMap<>();
            info.put("local_user_id", Long.toString(userId));
            info.put("display_name", r.getString("name"));
            info.put("is_shadow", false);
            info.put("can_login", true);
            info.put("is_site_admin", isSiteAdmin(userId));
            info.put("privacy", privacy);
            List<Map<String, String>> badges = ImSiteBadge.toAdapterList(localSiteBadges(userId));
            if (!badges.isEmpty()) info.put("badges", badges);
            String url = localAvatarPath(r.getString("avatar"));
            if (url != null && media.inspect(url) != null) info.put("avatar_media_id", avatarId(userId, url));
            return info;
        }, userId), "用户不存在");
    }

    private static String localAvatarPath(String url)
    {
        if (url == null) return null;
        if (url.startsWith("/statics/")) return "/file" + url;
        return url.startsWith("/file/statics/") ? url : null;
    }

    private static String avatarId(long userId, String url)
    {
        return "avatar-" + userId + "-" + UUID.nameUUIDFromBytes(url.getBytes(StandardCharsets.UTF_8)).toString().replace("-", "");
    }

    @Transactional(transactionManager = "imTransactionManager", propagation = Propagation.REQUIRES_NEW)
    public void appendProfileChange(long userId)
    {
        if (!enabled || isShadowId(userId)) return;
        Room room = first("""
                SELECT f.* FROM im_federation_room f JOIN im_group_member m ON m.group_id=f.group_id
                 WHERE m.user_id=? ORDER BY f.archived,m.status,f.group_id LIMIT 1
                """, ImFederationStore::room, userId);
        if (room == null) return;
        String deleted = first("SELECT del_flag FROM sys_user WHERE user_id=?", (r, i) -> r.getString(1), userId);
        if (deleted == null || "2".equals(deleted))
        {
            append(room, userId, "kizuna.user.deleted", null, Map.of("placeholder_name", "已注销用户"), "[用户已注销]");
            return;
        }
        if (room.archived()) return;
        Map<String, Object> profile;
        try { profile = profile(userId); }
        catch (ImFederationFailure inactive) { return; }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("display_name", profile.get("display_name"));
        if (profile.containsKey("avatar_media_id")) payload.put("avatar_media_id", profile.get("avatar_media_id"));
        if (profile.containsKey("badges")) payload.put("badges", profile.get("badges"));
        append(room, userId, "kizuna.user.profile", null, payload, "[用户更新了资料]");
    }

    public Long findDirectConversation(long userId, String address)
    {
        return first("""
                SELECT f.group_id FROM im_federation_room f
                  JOIN im_group_member me ON me.group_id=f.group_id AND me.user_id=? AND me.status='0'
                  JOIN im_group_member other ON other.group_id=f.group_id AND other.status='0'
                  JOIN im_federation_shadow_user s ON s.user_id=other.user_id AND s.federation_id=?
                 WHERE f.kind='direct' AND f.archived=FALSE ORDER BY f.group_id LIMIT 1
                """, (r, i) -> r.getLong(1), userId, address);
    }

    @Transactional(transactionManager = "imTransactionManager", isolation = Isolation.READ_COMMITTED)
    Map<String, Object> openDirectMessage(long userId, JsonNode request)
    {
        String target = requiredText(request, "target_federation_id");
        String address = requiredText(request, "federation_room_id");
        requiredText(request, "txn_id");
        validateAddress(target, USER_ADDRESS);
        validateAddress(address, EVENT_ADDRESS);
        if (domain.equals(addressDomain(target)) || !domain.equals(addressDomain(address)))
            throw ImFederationFailure.invalid("跨站私聊地址无效");
        if (isShadowId(userId)) throw ImFederationFailure.shadowForbidden();
        required(first("SELECT user_id FROM sys_user WHERE user_id=? AND status='0' AND del_flag='0' FOR UPDATE",
                (r, i) -> r.getLong(1), userId), "用户不存在");
        Room previous = first("SELECT * FROM im_federation_room WHERE direct_initiator_id=? AND direct_target=?",
                ImFederationStore::room, userId, target);
        if (previous != null) return getRoom(previous.groupId());

        Shadow other = required(shadowByAddress(target), "远端用户不存在");
        ImGroup group = createFederatedGroup(shorten(other.name(), 30), userId, 1);
        jdbc.update("""
                INSERT INTO im_federation_room (group_id,federation_room_id,owner_domain,role,kind,direct_initiator_id,direct_target)
                VALUES (?,?,?,'owner','direct',?,?)
                """, group.getId(), address, domain, userId, target);
        insertFederatedMember(group, userId, ImGroupMember.ROLE_OWNER, null);
        return getRoom(group.getId());
    }

    private ImGroup createFederatedGroup(String name, long ownerId, int memberCount)
    {
        ImGroup group = new ImGroup();
        group.setGroupName(name);
        group.setOwnerId(ownerId);
        group.setGroupAvatar("");
        group.setMemberCount(memberCount);
        group.setStatus("0");
        group.setDelFlag("0");
        groups.insert(group);
        return group;
    }

    private void insertFederatedMember(ImGroup group, long userId, int role, ImGroupMember previous)
    {
        ImGroupMember member = new ImGroupMember();
        member.setGroupId(group.getId());
        member.setUserId(userId);
        member.setRole(role);
        long latest = group.getLastMessageId() == null ? 0L : group.getLastMessageId();
        // 被移出或退群后重新加入跨站群时，保留最初的入群水位（join_message_id），避免丢失历史聊天记录。
        long joinWatermark = previous != null && previous.getJoinMessageId() != null
                ? previous.getJoinMessageId()
                : latest;
        member.setJoinMessageId(joinWatermark);
        member.setLastReadMessageId(latest);
        member.setUnreadCount(0);
        member.setJoinTime(LocalDateTime.now());
        member.setStatus("0");
        member.setCreateTime(member.getJoinTime());
        member.setUpdateTime(member.getJoinTime());
        members.insertOrRejoin(member);
    }

    @Transactional(transactionManager = "imTransactionManager")
    public Map<String, Object> enable(Long groupId, Long actorId, String federationRoomId)
    {
        checkLocalActor(actorId);
        ImGroup group = lockGroup(groupId);
        if (!Objects.equals(group.getOwnerId(), actorId)) throw ImFederationFailure.forbidden("仅群主可开启联邦");
        validateAddress(federationRoomId, EVENT_ADDRESS);
        if (!domain.equals(addressDomain(federationRoomId))) throw ImFederationFailure.invalid("联邦房间归属域名与本站不一致");
        Room room = findRoom(groupId);
        if (room == null)
        {
            room = new Room(groupId, federationRoomId, domain, "owner", false);
            jdbc.update("INSERT INTO im_federation_room (group_id,federation_room_id,owner_domain,role) VALUES (?,?,?,?)",
                    groupId, federationRoomId, domain, room.role());
            // 边车从成员快照建群。额外发 member.join 会被判定为重复入群并进入死信。
            append(room, actorId, "kizuna.room.federated", activeBot(room) != null ? BOT_SNAPSHOT_TXN : null,
                    Map.of("federation_room_id", federationRoomId, "role", room.role(), "owner_domain", domain), "[群已开启联邦]");
            recordFederatedNotice(groupId, actorId, ImGroupNoticeContent.ACTION_FEDERATION_ENABLED,
                    actorId, displayName(actorId), null, null, null);
            publishFederationChanged(groupId, actorId, group.getMemberCount());
        }
        else if (!room.isOwner() || room.archived())
        {
            throw ImFederationFailure.conflict("当前房间不能开启联邦");
        }
        return roomResponse(group, room);
    }

    @Transactional(transactionManager = "imTransactionManager")
    public Map<String, Object> invite(Long groupId, Long actorId, String targetFederationId, String txnId)
    {
        checkLocalActor(actorId);
        ImGroup group = lockGroup(groupId);
        Room room = activeRoom(groupId);
        if (room.isDirect() || !room.isOwner() || !Objects.equals(group.getOwnerId(), actorId))
        {
            throw ImFederationFailure.forbidden("仅联邦群的归属站群主可邀请成员");
        }
        validateAddress(targetFederationId, USER_ADDRESS);
        if (domain.equals(addressDomain(targetFederationId))) throw ImFederationFailure.invalid("请从群成员列表添加本站用户");
        admitBots(room);
        return appendInvite(room, actorId, targetFederationId, txnId);
    }

    @Transactional(transactionManager = "imTransactionManager")
    public void revokeInvite(long groupId, long actorId, String invitationId)
    {
        checkLocalActor(actorId);
        ImGroup group = lockGroup(groupId);
        Room room = activeRoom(groupId);
        if (room.isDirect() || !room.isOwner() || !Objects.equals(group.getOwnerId(), actorId))
            throw ImFederationFailure.forbidden("仅归属站群主可以撤销联邦邀请");
        String type = "kizuna.room.invite.revoke";
        if (outboxTxn(groupId, type, invitationId) != null) return;
        String target = required(first("""
                SELECT JSON_UNQUOTE(JSON_EXTRACT(payload,'$.target_federation_id'))
                  FROM im_federation_outbox
                 WHERE group_id=? AND event_type='kizuna.room.invite'
                   AND JSON_UNQUOTE(JSON_EXTRACT(payload,'$.invitation_id'))=?
                """, (r, i) -> r.getString(1), groupId, invitationId), "联邦邀请不存在");
        String latest = first("""
                SELECT JSON_UNQUOTE(JSON_EXTRACT(payload,'$.invitation_id'))
                  FROM im_federation_outbox
                 WHERE group_id=? AND event_type='kizuna.room.invite'
                   AND JSON_UNQUOTE(JSON_EXTRACT(payload,'$.target_federation_id'))=?
                 ORDER BY cursor_id DESC LIMIT 1
                """, (r, i) -> r.getString(1), groupId, target);
        if (!invitationId.equals(latest)) throw ImFederationFailure.conflict("该用户已有更新的邀请，请刷新成员列表");
        append(room, actorId, type, invitationId,
                Map.of("target", target, "invitation_id", invitationId, "reason", INVITE_REVOKED), "[邀请已撤销]");
        Shadow invited = shadowByAddress(target);
        if (invited != null && members.exitMember(groupId, invited.userId()) > 0)
        {
            groups.adjustMemberCount(groupId, -1);
            publishMember(groupId, invited.userId(), json.createObjectNode().put("actor_federation_id", actorId + "@" + domain),
                    ImGroupEventVO.ACTION_MEMBER_REMOVED);
        }
    }

    private Map<String, Object> appendInvite(Room room, long actorId, String target, String txn)
    {
        if (txn == null || txn.isBlank() || txn.length() > 128) throw ImFederationFailure.invalid("邀请事务 ID 无效");
        String eventType = "kizuna.room.invite";
        Map<String, Object> prior = outboxTxn(room.groupId(), eventType, txn);
        if (prior == null)
        {
            String invitation = UUID.randomUUID().toString();
            append(room, actorId, eventType, txn,
                    Map.of("invitation_id", invitation, "target_federation_id", target), "[邀请成员]");
            prior = outboxTxn(room.groupId(), eventType, txn);
        }
        JsonNode payload = (JsonNode) prior.get("payload");
        if (!target.equals(payload.path("target_federation_id").asText())
                || !Long.toString(actorId).equals(prior.get("actor_local_user_id")))
        {
            throw ImFederationFailure.conflict("邀请事务 ID 已用于其他请求");
        }
        return Map.of("invitation_id", payload.path("invitation_id").asText(),
                "local_room_id", room.groupId().toString(), "federation_room_id", room.federationRoomId(),
                "target_federation_id", target, "txn_id", txn, "created_at", prior.get("occurred_at"));
    }

    @Transactional(transactionManager = "imTransactionManager")
    public Map<String, Object> disable(Long groupId, Long actorId)
    {
        ImGroup group = lockGroup(groupId);
        Room room = activeOrArchivedRoom(groupId);
        if (room.isOwner() && actorId == null)
        {
            throw ImFederationFailure.forbidden("仅归属站群主可以关闭跨站群聊");
        }
        if (actorId != null)
        {
            if (room.isDirect()) throw ImFederationFailure.forbidden("跨站私聊不支持群联邦设置");
            checkLocalActor(actorId);
            boolean allowed = room.isOwner()
                    ? Objects.equals(group.getOwnerId(), actorId) : isActiveMember(groupId, actorId);
            if (!allowed) throw ImFederationFailure.forbidden("无权退出房间联邦");
        }
        if (!room.archived())
        {
            jdbc.update("UPDATE im_federation_room SET archived=TRUE WHERE group_id=?", groupId);
            if (actorId != null)
            {
                append(room, actorId, "kizuna.room.unfederate", null, Map.of("federation_room_id", room.federationRoomId()), "[退出联邦]");
            }
            int removed = room.isOwner() ? exitRemoteMembers(groupId) : 0;
            if (!room.isDirect() && actorId != null)
            {
                recordFederatedNotice(groupId, actorId, ImGroupNoticeContent.ACTION_FEDERATION_DISABLED,
                        actorId, displayName(actorId), null, null, null);
            }
            publishFederationChanged(groupId, actorId, group.getMemberCount() - removed);
        }
        return roomResponse(group, findRoom(groupId));
    }

    private boolean isActiveMember(Long groupId, Long userId)
    {
        ImGroupMember member = members.selectMember(groupId, userId);
        return member != null && ImGroupMember.STATUS_ACTIVE.equals(member.getStatus());
    }

    private int exitRemoteMembers(Long groupId)
    {
        int removed = jdbc.update("""
                UPDATE im_group_member m
                  JOIN im_federation_shadow_user s ON s.user_id=m.user_id
                   SET m.status='1',m.update_time=CURRENT_TIMESTAMP(3)
                 WHERE m.group_id=? AND m.status='0'
                """, groupId);
        if (removed > 0)
        {
            groups.adjustMemberCount(groupId, -removed);
        }
        return removed;
    }

    private void publishFederationChanged(Long groupId, Long actorId, Integer memberCount)
    {
        ImGroupEventVO view = new ImGroupEventVO();
        view.setGroupId(groupId);
        view.setAction(ImGroupEventVO.ACTION_FEDERATION_CHANGED);
        view.setActorUserId(actorId);
        view.setMemberCount(memberCount);
        view.setTime(LocalDateTime.now());
        events.publishEvent(new ImGroupActionEvent(view, localMembers(groupId)));
    }

    Map<String, Object> getRoom(long groupId)
    {
        ImGroup group = required(groups.selectById(groupId), "群聊不存在");
        if (!"0".equals(group.getDelFlag())) throw ImFederationFailure.missing("群聊不存在");
        Room room = findRoom(groupId);
        if (room != null && room.isDirect() && room.isOwner())
        {
            // 本站会话标题显示远端用户，发给接收方的标题显示本站发起人。
            return roomResponse(shorten(displayName(group.getOwnerId()), 30), room);
        }
        return roomResponse(group, room);
    }

    Map<String, Object> roomList(String role, long after, int limit)
    {
        String roleFilter = role.isEmpty() ? "" : " AND f.role=?";
        if (!role.isEmpty() && !List.of("owner", "mirror").contains(role))
            throw ImFederationFailure.invalid("无效联邦角色");
        Object[] params = role.isEmpty() ? new Object[] { after, limit + 1 } : new Object[] { after, role, limit + 1 };
        List<Map<String, Object>> rows = jdbc.query("""
                SELECT f.*, COALESCE(NULLIF(initiator.nick_name,''), initiator.user_name, g.group_name) AS federation_name
                  FROM im_federation_room f JOIN im_group g ON g.id=f.group_id
                  LEFT JOIN sys_user initiator ON f.kind='direct' AND f.role='owner' AND initiator.user_id=g.owner_id
                 WHERE f.group_id>?
                """ + roleFilter + " ORDER BY f.group_id LIMIT ?",
                (r, i) -> roomResponse(shorten(r.getString("federation_name"), 30), room(r, i)), params);
        return page(rows, limit, "local_room_id");
    }

    @Transactional(transactionManager = "imTransactionManager", isolation = Isolation.READ_COMMITTED)
    Map<String, Object> upsertMirror(JsonNode request)
    {
        String address = requiredText(request, "federation_room_id");
        String owner = requiredText(request, "owner_domain");
        String name = shorten(requiredText(request, "name"), 30);
        validateAddress(address, EVENT_ADDRESS);
        if (domain.equals(owner) || domain.equals(addressDomain(address))) throw ImFederationFailure.invalid("镜像群归属域名无效");
        String kind = requiredText(request, "kind");
        if (!List.of("group", "direct").contains(kind)) throw ImFederationFailure.unsupported();

        Room room = findRoomByAddress(address);
        if (room == null)
        {
            ImGroup group = createFederatedGroup(name, 0L, 0);
            try
            {
                jdbc.update("INSERT INTO im_federation_room(group_id,federation_room_id,owner_domain,role,kind) VALUES(?,?,?,'mirror',?)",
                        group.getId(), address, owner, kind);
            }
            catch (DuplicateKeyException duplicate)
            {
                // 并发建镜像时，映射表的唯一键确定胜者，移除本事务的空壳群。
                groups.deleteById(group.getId());
                required(findRoomByAddress(address), "镜像群不存在");
            }
            room = required(findRoomByAddress(address), "镜像群不存在");
        }
        if (!kind.equals(room.kind())) throw ImFederationFailure.conflict("联邦房间类型已确定");
        // 群主转让到其他站点后，房间地址不变而归属站改变。
        if (!room.isOwner() && !owner.equals(room.ownerDomain()))
            jdbc.update("UPDATE im_federation_room SET owner_domain=? WHERE group_id=? AND role='mirror'", owner, room.groupId());
        return mirror(required(findRoomByAddress(address), "镜像群不存在").groupId());
    }

    Map<String, Object> mirrorByAddress(String address)
    {
        Room room = required(findRoomByAddress(address), "镜像群不存在");
        if (!"mirror".equals(room.role())) throw ImFederationFailure.missing("镜像群不存在");
        return mirror(room.groupId());
    }

    Map<String, Object> mirrors(long after, int limit)
    {
        List<Map<String, Object>> rows = jdbc.query("""
                SELECT f.*,g.group_name
                  FROM im_federation_room f JOIN im_group g ON f.group_id=g.id
                 WHERE f.role='mirror' AND f.group_id>? ORDER BY f.group_id LIMIT ?
                """, (r, i) -> mirrorResponse(r.getString("group_name"), room(r, i), timestamp(r, "updated_at")), after, limit + 1);
        return page(rows, limit, "local_room_id");
    }

    private Map<String, Object> mirror(long groupId)
    {
        return required(first("""
                SELECT f.*,g.group_name
                  FROM im_federation_room f JOIN im_group g ON f.group_id=g.id
                 WHERE f.group_id=? AND f.role='mirror'
                """, (r, i) -> mirrorResponse(r.getString("group_name"), room(r, i), timestamp(r, "updated_at")), groupId), "镜像群不存在");
    }

    Map<String, Object> shadow(String address)
    {
        return shadowResponse(required(shadowByAddress(address), "影子身份不存在"));
    }

    @Transactional(transactionManager = "imTransactionManager")
    Map<String, Object> upsertShadow(JsonNode request)
    {
        String address = requiredText(request, "federation_id");
        validateAddress(address, USER_ADDRESS);
        if (domain.equals(addressDomain(address))) throw ImFederationFailure.invalid("本站用户不能映射为影子身份");
        String name = shorten(requiredText(request, "display_name"), 160);
        Shadow previous = shadowByAddress(address);
        if (previous != null && previous.anonymized()) return shadowResponse(previous);
        String avatarUrl = request.path("avatar_url").asText("");
        String mediaId = request.path("avatar_media_id").asText("");
        if (!USER_ADDRESS.matcher(mediaId).matches() || !addressDomain(mediaId).equals(addressDomain(address))) mediaId = "";
        ShadowAvatar avatar = resolveShadowAvatar(previous, mediaId, avatarUrl);
        List<ImSiteBadge> badges = ImSiteBadge.fromJsonNode(request.path("badges"));
        String badgesJson = ImSiteBadge.toJson(json, badges);
        jdbc.update("""
                INSERT INTO im_federation_shadow_user(federation_id, display_name, avatar_url, avatar_media_id, bio, is_bot, site_badges) VALUES (?,?,?,?,?,?,?)
                ON DUPLICATE KEY UPDATE display_name=IF(anonymized, display_name, VALUES(display_name)),
                  avatar_url=IF(anonymized, avatar_url, VALUES(avatar_url)),
                  avatar_media_id=IF(anonymized, avatar_media_id, VALUES(avatar_media_id)), bio=IF(anonymized, bio, VALUES(bio)),
                  is_bot=VALUES(is_bot),
                  site_badges=IF(anonymized, NULL, VALUES(site_badges))
                """, address, name, avatar.url(), avatar.mediaId(),
                shorten(request.path("bio").asText(""), 500), request.path("is_bot").asBoolean(false), badgesJson);
        Shadow shadow = required(shadowByAddress(address), "影子身份不存在");
        if (previous != null && (!previous.name().equals(shadow.name()) || !previous.avatar().equals(shadow.avatar())
                || previous.bot() != shadow.bot() || !Objects.equals(previous.badges(), shadow.badges())))
            publishIdentity(shadow);
        return shadowResponse(shadow);
    }

    private record ShadowAvatar(String url, String mediaId) {}

    private ShadowAvatar resolveShadowAvatar(Shadow previous, String mediaId, String avatarUrl)
    {
        if (mediaId.isEmpty() && avatarUrl.isBlank()) return new ShadowAvatar("", "");
        boolean hasLocalAvatar = previous != null && previous.avatar().startsWith("/statics/kizuna/")
                && media.inspect("/file" + previous.avatar()) != null;
        if (!mediaId.isEmpty() && hasLocalAvatar && mediaId.equals(previous.avatarMediaId()))
            return new ShadowAvatar(previous.avatar(), mediaId);
        String imported = mediaId.isEmpty() ? null : media.importAvatarById(mediaId);
        if (imported == null && !avatarUrl.isBlank()) imported = media.importAvatar(avatarUrl);
        if (imported != null) return new ShadowAvatar(imported.substring("/file".length()), mediaId);
        return hasLocalAvatar ? new ShadowAvatar(previous.avatar(), previous.avatarMediaId()) : new ShadowAvatar("", mediaId);
    }

    Map<String, Object> shadows(long after, int limit)
    {
        List<Map<String, Object>> rows = jdbc.query("""
                SELECT * FROM im_federation_shadow_user WHERE user_id>? ORDER BY user_id LIMIT ?
                """, (r, i) -> shadowResponse(shadow(r, i)), after, limit + 1);
        return page(rows, limit, "local_user_id");
    }

    @Transactional(transactionManager = "imTransactionManager")
    Map<String, Object> anonymizeShadow(String address, JsonNode request)
    {
        Shadow previous = required(shadowByAddress(address), "影子身份不存在");
        String placeholder = request.path("placeholder_name").asText("已注销用户");
        jdbc.update("""
                UPDATE im_federation_shadow_user SET display_name=?, avatar_url='', avatar_media_id='', bio='', is_bot=FALSE, site_badges=NULL, anonymized=TRUE
                 WHERE federation_id=? AND anonymized=FALSE
                """, shorten(placeholder.isBlank() ? "已注销用户" : placeholder, 160), address);
        Shadow shadow = required(shadowByAddress(address), "影子身份不存在");
        if (!previous.anonymized()) publishIdentity(shadow);
        return shadowResponse(shadow);
    }

    private void publishIdentity(Shadow shadow)
    {
        List<Long> rooms = jdbc.queryForList("""
                SELECT group_id FROM im_group_member WHERE user_id=? AND status='0'
                """, Long.class, shadow.userId());
        for (long groupId : rooms)
        {
            ImGroupEventVO view = new ImGroupEventVO();
            view.setGroupId(groupId);
            view.setAction(ImGroupEventVO.ACTION_MEMBER_IDENTITY_UPDATED);
            view.setMemberUserId(shadow.userId());
            view.setMemberNickName(shadow.name());
            view.setTime(LocalDateTime.now());
            events.publishEvent(new ImGroupActionEvent(view, localMembers(groupId)));
        }
    }

    Map<String, Object> roomMembers(long groupId)
    {
        getRoom(groupId);
        Room room = findRoom(groupId);
        List<Map<String, Object>> rows = jdbc.query("""
                SELECT m.user_id, m.role, m.status,
                       (m.muted AND (m.federation_muted_until IS NULL OR m.federation_muted_until > CURRENT_TIMESTAMP(3))) AS muted,
                       s.federation_id, COALESCE(s.is_bot AND NOT s.anonymized, FALSE) AS is_bot
                  FROM im_group_member m LEFT JOIN im_federation_shadow_user s ON s.user_id=m.user_id
                 WHERE m.group_id=? ORDER BY m.user_id
                """, (r, i) -> memberResponse(r.getLong("user_id"), r.getString("federation_id"),
                r.getInt("role"), "0".equals(r.getString("status")), r.getBoolean("muted"), r.getBoolean("is_bot")), groupId);
        if (room != null && room.isOwner() && !room.isDirect() && !room.archived())
        {
            Boolean initial = initializingRoomBots.get(groupId);
            if (initial != null ? initial : activeBot(room) != null)
            {
                rows.add(Map.of("local_user_id", ImFederatedBot.localId(room.federationRoomId()),
                        "is_shadow", false, "is_bot", true, "role", "member", "active", true, "muted", false));
            }
        }
        return Map.of("items", rows);
    }

    @Transactional(transactionManager = "imTransactionManager")
    Map<String, Object> applyMemberChange(long groupId, String address, JsonNode request)
    {
        ImGroup group = lockGroup(groupId);
        Room room = activeRoom(groupId);
        if (room.isOwner() && !room.isDirect()
                && address.equals(ImFederatedBot.localId(room.federationRoomId()) + "@" + domain))
        {
            return applyLocalBotMemberChange(groupId, room, address, request);
        }
        long userId = resolveUser(address);
        long seq = sequence(request);
        Long last = first("SELECT seq FROM im_federation_member_seq WHERE group_id=? AND user_id=?",
                (r, i) -> r.getLong(1), groupId, userId);
        ImGroupMember previous = members.selectMember(groupId, userId);
        if (last != null && last >= seq) return memberResponse(userId, address, previous);

        String action = requiredText(request, "action");
        String actor = request.path("actor_federation_id").asText();
        boolean ownerEcho = room.isOwner() && USER_ADDRESS.matcher(actor).matches() && domain.equals(addressDomain(actor))
                && !INVITE_REVOKED.equals(request.path("reason").asText())
                && List.of("kick", "mute", "unmute", "role").contains(action);
        if (ownerEcho)
        {
            // 本站群管理已经提交，回声只推进事件序号。
        }
        else if ("join".equals(action))
        {
            int role = roleValue(request.path("role").asText("member"));
            if (isShadowId(userId) && request.path("is_bot").asBoolean(false))
                jdbc.update("UPDATE im_federation_shadow_user SET is_bot=TRUE WHERE user_id=? AND anonymized=FALSE", userId);
            if (room.isDirect() && previous == null) checkDirectMember(room, group, userId, address);
            if (previous == null || !"0".equals(previous.getStatus()))
            {
                insertFederatedMember(group, userId, role, previous);
                groups.adjustMemberCount(groupId, 1);
                if (role == 1 && group.getOwnerId() == 0L)
                {
                    jdbc.update("UPDATE im_group SET owner_id=? WHERE id=?", userId, groupId);
                }
                if (room.isDirect() && isShadowId(userId))
                {
                    jdbc.update("UPDATE im_group SET group_name=? WHERE id=?", shorten(displayName(userId), 30), groupId);
                }
                publishMember(groupId, userId, request, ImGroupEventVO.ACTION_MEMBER_JOINED);
                if (!room.isDirect())
                {
                    Long actorId = resolveOptionalActorId(actor);
                    recordFederatedNotice(groupId, actorId != null ? actorId : userId,
                            ImGroupNoticeContent.ACTION_MEMBER_JOINED,
                            actorId, actorId != null ? displayName(actorId) : null,
                            userId, displayName(userId), null);
                }
            }
        }
        else if ("leave".equals(action))
        {
            if (previous != null && "0".equals(previous.getStatus()))
            {
                members.exitMember(groupId, userId);
                groups.adjustMemberCount(groupId, -1);
                publishMember(groupId, userId, request, ImGroupEventVO.ACTION_MEMBER_LEFT);
                if (!room.isDirect())
                {
                    recordFederatedNotice(groupId, userId, ImGroupNoticeContent.ACTION_MEMBER_LEFT,
                            userId, displayName(userId), userId, displayName(userId), null);
                }
            }
        }
        else if (previous != null && "0".equals(previous.getStatus()))
        {
            Long actorId = resolveOptionalActorId(actor);
            long senderId = actorId != null ? actorId : userId;
            String actorName = actorId != null ? displayName(actorId) : null;
            switch (action)
            {
                case "kick" -> {
                    members.exitMember(groupId, userId);
                    groups.adjustMemberCount(groupId, -1);
                    publishMember(groupId, userId, request, ImGroupEventVO.ACTION_MEMBER_REMOVED);
                    if (!room.isDirect())
                    {
                        recordFederatedNotice(groupId, senderId, ImGroupNoticeContent.ACTION_MEMBER_REMOVED,
                                actorId, actorName, userId, displayName(userId), null);
                    }
                }
                case "mute", "unmute" -> {
                    boolean mute = "mute".equals(action);
                    LocalDateTime until = mute ? muteUntil(request.path("muted_until").asText("")) : null;
                    String reason = mute ? shorten(request.path("reason").asText(""), 200) : "";
                    jdbc.update("UPDATE im_group_member SET muted=?,federation_muted_until=?,mute_reason=? WHERE group_id=? AND user_id=?",
                            mute, until, reason.isEmpty() ? null : reason, groupId, userId);
                    publishMember(groupId, userId, request, "mute".equals(action)
                            ? ImGroupEventVO.ACTION_MEMBER_MUTED : ImGroupEventVO.ACTION_MEMBER_UNMUTED);
                    if (!room.isDirect())
                    {
                        recordFederatedNotice(groupId, senderId,
                                mute ? ImGroupNoticeContent.ACTION_MEMBER_MUTED : ImGroupNoticeContent.ACTION_MEMBER_UNMUTED,
                                actorId, actorName, userId, displayName(userId), reason.isEmpty() ? null : reason);
                    }
                }
                case "role" -> {
                    int role = roleValue(request.path("role").asText());
                    jdbc.update("UPDATE im_group_member SET role=? WHERE group_id=? AND user_id=?", role, groupId, userId);
                    publishMember(groupId, userId, request, role == ImGroupMember.ROLE_ADMIN
                            ? ImGroupEventVO.ACTION_ADMIN_GRANTED : ImGroupEventVO.ACTION_ADMIN_REVOKED);
                    if (!room.isDirect())
                    {
                        recordFederatedNotice(groupId, senderId,
                                role == ImGroupMember.ROLE_ADMIN
                                        ? ImGroupNoticeContent.ACTION_ADMIN_GRANTED
                                        : ImGroupNoticeContent.ACTION_ADMIN_REVOKED,
                                actorId, actorName, userId, displayName(userId), null);
                    }
                }
                default -> throw ImFederationFailure.invalid("未知成员操作");
            }
        }
        else if (!List.of("kick", "mute", "unmute", "role").contains(action))
        {
            throw ImFederationFailure.invalid("未知成员操作");
        }
        jdbc.update("""
                INSERT INTO im_federation_member_seq(group_id,user_id,seq) VALUES(?,?,?)
                ON DUPLICATE KEY UPDATE seq=VALUES(seq)
                """, groupId, userId, seq);
        return memberResponse(userId, address, members.selectMember(groupId, userId));
    }

    /** 处理本群虚拟机器人在联邦中被踢出、重新加入或禁言时的状态同步，保持两站一致。 */
    private Map<String, Object> applyLocalBotMemberChange(long groupId, Room room, String address, JsonNode request)
    {
        long seq = sequence(request);
        Long last = first("SELECT seq FROM im_federation_member_seq WHERE group_id=? AND user_id=?",
                (r, i) -> r.getLong(1), groupId, ImGroupBotService.BOT_USER_ID);
        if (last != null && last >= seq)
        {
            return localBotMemberResponse(room, activeBot(room) != null);
        }
        String action = requiredText(request, "action");
        String actor = request.path("actor_federation_id").asText();
        Long actorId = resolveOptionalActorId(actor);
        String actorName = actorId != null ? displayName(actorId) : null;
        ImFederatedBot bot = historicalBot(room);
        String botName = bot != null ? bot.name() : ImGroupBotService.DEFAULT_BOT_NAME;
        boolean active;
        switch (action)
        {
            case "kick", "leave" -> {
                jdbc.update("""
                        INSERT INTO im_group_bot(group_id,enabled,bot_name,bot_avatar) VALUES(?,0,?,'')
                        ON DUPLICATE KEY UPDATE enabled=0
                        """, groupId, botName);
                active = false;
                if ("kick".equals(action) && actorId != null)
                {
                    recordFederatedNotice(groupId, actorId, ImGroupNoticeContent.ACTION_MEMBER_REMOVED,
                            actorId, actorName, ImGroupBotService.BOT_USER_ID, botName, null);
                }
            }
            case "join" -> {
                jdbc.update("""
                        INSERT INTO im_group_bot(group_id,enabled,bot_name,bot_avatar) VALUES(?,1,?,'')
                        ON DUPLICATE KEY UPDATE enabled=1
                        """, groupId, botName);
                active = true;
                if (actorId != null)
                {
                    recordFederatedNotice(groupId, actorId, ImGroupNoticeContent.ACTION_MEMBER_JOINED,
                            actorId, actorName, ImGroupBotService.BOT_USER_ID, botName, null);
                }
            }
            case "mute", "unmute", "role" -> active = activeBot(room) != null;
            default -> throw ImFederationFailure.invalid("未知成员操作");
        }
        jdbc.update("""
                INSERT INTO im_federation_member_seq(group_id,user_id,seq) VALUES(?,?,?)
                ON DUPLICATE KEY UPDATE seq=VALUES(seq)
                """, groupId, ImGroupBotService.BOT_USER_ID, seq);
        return localBotMemberResponse(room, active);
    }

    private Map<String, Object> localBotMemberResponse(Room room, boolean active)
    {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("local_user_id", ImFederatedBot.localId(room.federationRoomId()));
        item.put("is_shadow", false);
        item.put("is_bot", true);
        item.put("role", "member");
        item.put("active", active);
        item.put("muted", false);
        return item;
    }

    private Long resolveOptionalActorId(String actor)
    {
        if (actor == null || !USER_ADDRESS.matcher(actor).matches()) return null;
        if (domain.equals(addressDomain(actor)))
        {
            try { return Long.valueOf(actor.substring(0, actor.indexOf('@'))); }
            catch (NumberFormatException ignored) { return null; }
        }
        Shadow shadow = shadowByAddress(actor);
        return shadow != null ? shadow.userId() : null;
    }

    private void recordFederatedNotice(long groupId, long senderId, String action,
                                       Long actorId, String actorName,
                                       Long targetId, String targetName, String detail)
    {
        if (senderId <= 0) return;
        LocalDateTime now = LocalDateTime.now();
        ImGroupMessage notice = new ImGroupMessage();
        notice.setClientMsgId("notice-" + UUID.randomUUID());
        notice.setGroupId(groupId);
        notice.setSenderId(senderId);
        notice.setContent(ImGroupNoticeContent.encode(json, action, actorId, actorName, targetId, targetName, detail));
        notice.setMsgType(ImMessageContentValidator.GROUP_NOTICE_MESSAGE_TYPE);
        notice.setMentionJson("");
        notice.setSenderHidden(false);
        notice.setDelFlag("0");
        notice.setSendTime(now);
        notice.setUpdateTime(now);
        messages.insert(notice);
        groups.updateAfterMessage(groupId, notice.getId(), now);
        ImGroupMessageVO view = ImGroupMessageVO.from(notice);
        decorateMessage(view);
        List<Long> recipients = localMembers(groupId);
        if (!recipients.isEmpty())
        {
            events.publishEvent(new ImGroupMessageCreatedEvent(view, recipients));
        }
    }

    private static LocalDateTime muteUntil(String value)
    {
        if (value.isEmpty()) return null;
        try { return LocalDateTime.ofInstant(Instant.parse(value), ZoneId.systemDefault()); }
        catch (DateTimeParseException exception) { throw ImFederationFailure.invalid("联邦禁言截止时间无效"); }
    }

    private void checkDirectMember(Room room, ImGroup group, long userId, String address)
    {
        if (room.isOwner())
        {
            String target = first("SELECT direct_target FROM im_federation_room WHERE group_id=?",
                    (r, i) -> r.getString(1), room.groupId());
            if (userId == group.getOwnerId() || address.equals(target)) return;
        }
        else
        {
            boolean remote = isShadowId(userId);
            List<Long> participants = jdbc.queryForList("SELECT user_id FROM im_group_member WHERE group_id=?",
                    Long.class, room.groupId());
            if ((!remote || room.ownerDomain().equals(addressDomain(address)))
                    && participants.stream().noneMatch(id -> isShadowId(id) == remote)) return;
        }
        throw ImFederationFailure.forbidden("用户不属于该跨站私聊");
    }

    private void publishMember(long groupId, long userId, JsonNode request, String action)
    {
        ImGroup group = groups.selectById(groupId);
        ImGroupEventVO view = new ImGroupEventVO();
        view.setGroupId(groupId);
        view.setAction(action);
        view.setMemberUserId(userId);
        view.setGroupName(group.getGroupName());
        view.setGroupAvatar(group.getGroupAvatar());
        view.setMemberCount(group.getMemberCount());
        view.setTime(LocalDateTime.now());
        Shadow member = isShadowId(userId) ? shadowById(userId) : null;
        if (member != null) view.setMemberNickName(member.name());
        String actor = request.path("actor_federation_id").asText();
        if (USER_ADDRESS.matcher(actor).matches() && domain.equals(addressDomain(actor)))
        {
            try { view.setActorUserId(Long.valueOf(actor.substring(0, actor.indexOf('@')))); }
            catch (NumberFormatException ignored) { /* 非 LXQ 本地账号由边车处理。 */ }
        }
        List<Long> receivers = new java.util.ArrayList<>(localMembers(groupId));
        if (!isShadowId(userId) && !receivers.contains(userId)) receivers.add(userId);
        events.publishEvent(new ImGroupActionEvent(view, receivers));
    }

    @Transactional(transactionManager = "imTransactionManager")
    Map<String, Object> writeMessage(long groupId, JsonNode request)
    {
        lockGroup(groupId);
        Room room = activeRoom(groupId);
        String address = requiredText(request, "federation_id");
        validateAddress(address, EVENT_ADDRESS);
        Message prior = messageByAddress(groupId, address);
        if (prior != null) return messageResponse(prior);

        long seq = sequence(request);
        String senderAddress = requiredText(request, "sender_federation_id");
        String type = requiredText(request, "event_type");
        long senderId = CARD_CREATE.equals(type) ? resolveCardSender(room, senderAddress) : resolveUser(senderAddress);
        JsonNode payload = request.path("content");
        if (!payload.isObject()) throw ImFederationFailure.invalid("消息内容须为 JSON 对象");
        String fallback = shorten(requiredText(request, "fallback_text"), 2000);
        String replyTo = request.path("reply_to_federation_id").asText(payload.path("reply_to").asText(""));
        if (!replyTo.isEmpty()) validateAddress(replyTo, EVENT_ADDRESS);
        String text = TEXT.equals(type) ? shorten(payload.path("body").asText(fallback), 2000) : fallback;
        if (text.isBlank()) text = fallback;

        String remoteTxn = request.path("txn_id").asText("");
        if (remoteTxn.isEmpty() || remoteTxn.length() > 128 || !isShadowId(senderId)) remoteTxn = null;

        ImGroupMessage message = new ImGroupMessage();
        message.setGroupId(groupId);
        message.setSenderId(senderId);
        message.setClientMsgId(UUID.randomUUID().toString());
        message.setContent(text);
        message.setMsgType(1);
        ImFederationPolls.Imported importedPoll = null;
        ImAttachmentDescriptor importedFile = null;
        boolean internal = false;
        JsonNode items = payload.path("items");
        if (MEDIA.equals(type) && items.size() == 1 && items.path(0).path("media_id").asText().startsWith("lxq-doc-"))
        {
            if (isShadowId(senderId) && isActiveMember(groupId,senderId))
                importedFile = media.importFile(items.path(0), addressDomain(senderAddress), senderId, attachments);
            if (importedFile != null)
            {
                message.setMsgType(ImMessageContentValidator.FILE_MESSAGE_TYPE);
                message.setContent(encoded(json, importedFile));
            }
            else message.setContent("[跨站文件未能取得，请检查两站文件服务后重新发送]");
        }
        else if (ImFederationCollaboration.TYPES.contains(type))
        {
            // 控制事件只保留幂等映射，不作为聊天文字投递，也不解析其中的提及。
            internal = !collaboration.apply(room, senderAddress, type, payload, message);
            if (internal)
            {
                message.setMsgType(ImMessageContentValidator.GROUP_NOTICE_MESSAGE_TYPE);
                message.setContent("");
            }
        }
        else if (MEDIA.equals(type) || STICKER.equals(type))
        {
            ImportedMedia imported = importMessageMedia(type, payload);
            if (imported != null)
            {
                message.setContent(imported.content());
                message.setMsgType(imported.messageType());
            }
        }
        else if (PAT.equals(type))
        {
            String content = importPat(groupId, senderId, payload);
            if (content != null)
            {
                message.setContent(content);
                message.setMsgType(ImMessageContentValidator.PAT_MESSAGE_TYPE);
            }
        }
        else if (POLL_CREATE.equals(type) && !room.isDirect())
        {
            importedPoll = polls.importPoll(groupId, senderId, payload);
            if (importedPoll != null)
            {
                message.setMsgType(ImMessageContentValidator.VOTE_MESSAGE_TYPE);
                message.setContent(importedPoll.cardContent());
            }
        }
        else if (CARD_CREATE.equals(type))
        {
            localizeCardImage(payload, "");
            message.setContent(shorten(CARD_PREFIX + payload.path("title").asText(fallback), 2000));
        }
        else if (!replyTo.isEmpty())
        {
            Message quoted = messageByAddress(groupId, replyTo);
            if (quoted != null && !quoted.redacted())
            {
                String label = MEDIA.equals(quoted.type())
                        ? mediaQuoteLabel(quoted.content(), payload.path("lxq_reply_media").asText()) : "";
                String quote = encoded(Map.of("quoteId", quoted.messageId(),
                        "quoteText", label.isEmpty() ? quoteSnapshot(quoted) : label,
                        "quoteSender", shorten(displayName(quoted.senderId()), 60), "text", text));
                if (quote.codePointCount(0, quote.length()) <= 2000)
                {
                    message.setContent(quote);
                    message.setMsgType(5);
                }
            }
        }
        long origin = request.path("origin_ts").asLong();
        message.setSendTime(origin > 0 && origin < 253402300799999L
                ? LocalDateTime.ofInstant(Instant.ofEpochMilli(origin), ZoneId.systemDefault()) : LocalDateTime.now());
        message.setUpdateTime(LocalDateTime.now());
        message.setDelFlag(internal ? "2" : "0");
        String mentionText = null;
        if (CARD_CREATE.equals(type))
        {
            // 卡片标题里的 @ 不是提及。
        }
        else if (message.getMsgType() == ImMessageContentValidator.TEXT_MESSAGE_TYPE
                || message.getMsgType() == ImMessageContentValidator.QUOTED_MESSAGE_TYPE)
        {
            mentionText = text;
        }
        else if (message.getMsgType() == ImMessageContentValidator.IMAGE_MESSAGE_TYPE
                || message.getMsgType() == ImMessageContentValidator.VIDEO_MESSAGE_TYPE)
        {
            String caption = payload.path("caption").asText("");
            if (!caption.isBlank()) mentionText = caption;
        }
        List<ImMentionVO> mentions = !room.isDirect() && mentionText != null
                ? resolveFederatedMentions(groupId, senderId, mentionText, TEXT.equals(type) ? room : null)
                : List.of();
        message.setMentionJson(ImMentionCodec.write(mentions));
        message.setSenderHidden(false);
        messages.insert(message);
        if (importedFile != null) attachments.bind(senderId, importedFile.attachmentId(), message.getId(), true);
        if (importedPoll != null)
        {
            polls.bind(importedPoll.voteId(), message.getId());
        }
        jdbc.update("""
                INSERT INTO im_federation_message (message_id,group_id,federation_id,seq,event_type,payload,fallback_text,reply_to,remote_txn_id)
                VALUES (?,?,?,?,?,?,?,?,?)
                """, message.getId(), room.groupId(), address, seq, type, encoded(payload), fallback, replyTo, remoteTxn);
        if (!internal) publishMessage(message, true);
        return messageResponse(required(messageById(groupId, message.getId()), "消息映射不存在"));
    }

    private String importPat(long groupId, long senderId, JsonNode payload)
    {
        String address = requiredText(payload, "target");
        validateAddress(address, USER_ADDRESS);
        Long targetId;
        if (domain.equals(addressDomain(address)))
        {
            targetId = positiveId(address.substring(0, address.indexOf('@')));
            if (isShadowId(targetId)) return null;
        }
        else
        {
            Shadow target = shadowByAddress(address);
            if (target == null) return null;
            targetId = target.userId();
        }
        if (members.selectMember(groupId, targetId) == null) return null;
        String action = shorten(payload.path("action").asText("拍了拍"), 20);
        return encoded(Map.of("actorId", senderId, "actorNickName", shorten(displayName(senderId), 100),
                "targetId", targetId, "targetNickName", shorten(displayName(targetId), 100),
                "action", action.isBlank() ? "拍了拍" : action, "suffix", shorten(payload.path("suffix").asText(), 80)));
    }

    private record ImportedMedia(int messageType, String content) {}

    /** 语音消息只带一个音频附件。正文是发送站给的转写或说明，没给时由用户按需转写。 */
    private ImportedMedia importVoice(JsonNode payload)
    {
        JsonNode item = payload.path("items").path(0);
        if (!ImFederationMedia.isAudioMime(item.path("mime_type").asText(""))) return null;
        ImFederationMedia.Imported imported = media.importAudio(item, Duration.ofSeconds(6));
        return imported == null ? null : new ImportedMedia(ImMessageContentValidator.VOICE_MESSAGE_TYPE,
                buildImportedVoiceContent(json, imported.url(), payload));
    }

    /** 时长只信发送站给出的扩展字段，否则留空，由客户端从音频元数据读取。 */
    static String buildImportedVoiceContent(ObjectMapper mapper, String url, JsonNode payload)
    {
        Map<String, Object> content = new LinkedHashMap<>();
        content.put("url", url);
        JsonNode duration = payload.path(VOICE_DURATION);
        if (duration.isIntegralNumber() && duration.canConvertToInt() && duration.asInt() >= 1
                && duration.asInt() <= ImMessageContentValidator.MAX_VOICE_DURATION_SECONDS) content.put("duration", duration.asInt());
        String caption = shorten(payload.path("caption").asText("").strip(), ImMessageContentValidator.MAX_CONTENT_LENGTH);
        if (!caption.isEmpty()) content.put("caption", caption);
        return encoded(mapper, content);
    }

    private record FallbackMedia(long messageId, String type, JsonNode payload) {}

    /**
     * 重新导入只存下回退文字的跨站媒体。边车签发的地址一天内有效，更早的消息不再尝试。
     *
     * @return 恢复的条数
     */
    int restoreFallbackMedia()
    {
        List<FallbackMedia> pending = jdbc.query("""
                SELECT f.message_id, f.event_type, f.payload
                  FROM im_federation_message f JOIN im_group_message m ON m.id = f.message_id
                 WHERE f.event_type IN (?,?) AND m.msg_type = 1 AND m.del_flag = '0' AND m.sender_id >= ?
                   AND m.content = f.fallback_text AND m.send_time > ?
                 ORDER BY f.message_id DESC LIMIT 500
                """, (r, i) -> new FallbackMedia(r.getLong(1), r.getString(2), parsed(r.getString(3))),
                MEDIA, STICKER, SHADOW_USER_START, LocalDateTime.now().minusDays(1));
        int restored = 0;
        for (FallbackMedia item : pending)
        {
            ImportedMedia imported = importMessageMedia(item.type(), item.payload());
            // 下载期间可能被撤回或编辑，只改仍是回退文字的消息。
            if (imported != null) restored += jdbc.update("""
                    UPDATE im_group_message m JOIN im_federation_message f ON f.message_id = m.id
                       SET m.msg_type = ?, m.content = ?
                     WHERE m.id = ? AND m.msg_type = 1 AND m.del_flag = '0' AND m.content = f.fallback_text
                    """, imported.messageType(), imported.content(), item.messageId());
        }
        return restored;
    }

    private ImportedMedia importMessageMedia(String type, JsonNode payload)
    {
        if (MEDIA.equals(type) && payload.path("items").size() == 1)
        {
            ImportedMedia voice = importVoice(payload);
            if (voice != null) return voice;
        }
        List<Map<String, Object>> entries = new ArrayList<>();
        Map<String, ImFederationMedia.Imported> importedCache = new LinkedHashMap<>();
        boolean sticker = STICKER.equals(type);
        JsonNode mediaItems = payload.path("items");
        if (!sticker && !mediaItems.isArray()) return null;
        Iterable<JsonNode> items = sticker ? List.of(payload) : mediaItems;
        String caption = shorten(payload.path("caption").asText(), 300);
        int attempted = 0;
        long deadline = System.nanoTime() + Duration.ofSeconds(6).toNanos();
        for (JsonNode item : items)
        {
            // 语音只按单条音频消息处理，混在其他媒体里的音频项不当作图片。
            if (ImFederationMedia.isAudioMime(item.path("mime_type").asText(""))) continue;
            if (++attempted > 12) break;
            String mediaId = item.path("media_id").asText("");
            ImFederationMedia.Imported imported = !mediaId.isEmpty() ? importedCache.get(mediaId) : null;
            if (imported == null)
            {
                long remaining = deadline - System.nanoTime();
                boolean deferredVideo = !sticker && ImFederationMedia.isVideoMime(item.path("mime_type").asText(""));
                if (remaining <= 0 && !deferredVideo) continue;
                Duration timeout = Duration.ofNanos(Math.max(1, remaining));
                imported = sticker ? media.importImage(item, timeout) : media.importMedia(item, timeout);
                if (imported != null && !mediaId.isEmpty()) importedCache.put(mediaId, imported);
            }
            if (imported != null)
            {
                Map<String, Object> entry = new LinkedHashMap<>();
                entry.put("url", imported.url());
                if (imported.video()) entry.put("mimeType", imported.mimeType());
                String alt = shorten(item.path("alt").asText(), 80);
                if (!alt.isBlank()) entry.put("alt", alt);
                int width = resolveImageDimension(item.path("width"), imported.width());
                int height = resolveImageDimension(item.path("height"), imported.height());
                if (width > 0 && height > 0)
                {
                    entry.put("width", width);
                    entry.put("height", height);
                }
                String kind = classifyFederatedMediaKind(mediaId);
                if (!imported.video())
                {
                    if (!sticker && ("emoji".equals(kind) || ("sticker".equals(kind)
                            && referencesInlineMedia(caption, mediaId, alt))))
                    {
                        entry.put("emoji", true);
                        entry.put("mediaId", mediaId);
                    }
                    else if ("sticker".equals(kind)) entry.put("sticker", true);
                }
                entries.add(entry);
            }
        }
        if (entries.isEmpty()) return null;
        if (entries.stream().noneMatch(entry -> entry.containsKey("mimeType")))
        {
            return new ImportedMedia(ImMessageContentValidator.IMAGE_MESSAGE_TYPE,
                    buildImportedImagesContent(json, type, entries, caption));
        }
        Map<String, Object> primary = entries.stream().filter(entry -> !Boolean.TRUE.equals(entry.get("emoji"))
                && !Boolean.TRUE.equals(entry.get("sticker"))).findFirst().orElse(entries.get(0));
        int messageType = primary.containsKey("mimeType") ? ImMessageContentValidator.VIDEO_MESSAGE_TYPE
                : ImMessageContentValidator.IMAGE_MESSAGE_TYPE;
        return new ImportedMedia(messageType, buildImportedVideoContent(json, entries, primary, caption));
    }

    static String buildImportedVideoContent(ObjectMapper mapper, List<Map<String, Object>> entries,
                                            Map<String, Object> primary, String caption)
    {
        Map<String, Object> content = new LinkedHashMap<>(primary);
        if (!caption.isBlank()) content.put("caption", caption);
        if (entries.size() > 1) content.put("items", entries);
        return encoded(mapper, content);
    }

    private static boolean referencesInlineMedia(String caption, String mediaId, String alt)
    {
        int at = mediaId.indexOf('@');
        if (at > 0 && caption.contains(":violet." + mediaId.substring(0, at) + ":")) return true;
        String name = alt.strip();
        if (name.isEmpty() || name.indexOf(':') >= 0) return false;
        return caption.contains(":" + name + ":") || (name.length() > 2 && name.startsWith("[") && name.endsWith("]")
                && caption.contains(":" + name.substring(1, name.length() - 1) + ":"));
    }

    static String classifyFederatedMediaKind(String mediaId)
    {
        if (mediaId == null || mediaId.isBlank()) return "";
        if (mediaId.startsWith("emoji-")) return "emoji";
        if (mediaId.startsWith("sticker-")) return "sticker";
        return "";
    }

    static String buildImportedImagesContent(ObjectMapper mapper, String type, List<Map<String, Object>> images, String caption)
    {
        if (images.isEmpty()) return null;
        Map<String, Object> content = new LinkedHashMap<>();
        Map<String, Object> first = images.get(0);
        content.put("url", first.get("url"));
        if (images.size() == 1)
        {
            if (first.containsKey("alt")) content.put("alt", first.get("alt"));
            if (first.containsKey("mediaId")) content.put("mediaId", first.get("mediaId"));
            if (first.containsKey("width") && first.containsKey("height"))
            {
                content.put("width", first.get("width"));
                content.put("height", first.get("height"));
            }
            if (Boolean.TRUE.equals(first.get("emoji"))) content.put("emoji", true);
            if (STICKER.equals(type) || Boolean.TRUE.equals(first.get("sticker"))) content.put("sticker", true);
        }
        else
        {
            content.put("images", images);
            if (images.stream().allMatch(item -> Boolean.TRUE.equals(item.get("emoji")))) content.put("emoji", true);
            if (STICKER.equals(type)) content.put("sticker", true);
        }
        if (caption != null && !caption.isBlank()) content.put("caption", caption);
        return encoded(mapper, content);
    }

    private static int resolveImageDimension(JsonNode declared, int intrinsic)
    {
        if (declared.isIntegralNumber() && declared.canConvertToInt())
        {
            int value = declared.asInt();
            if (value >= 1 && value <= 4096) return value;
        }
        return intrinsic >= 1 && intrinsic <= 4096 ? intrinsic : 0;
    }

    private List<ImMentionVO> resolveFederatedMentions(long groupId, long senderId, String text)
    {
        return resolveFederatedMentions(groupId, senderId, text, null);
    }

    private List<ImMentionVO> resolveFederatedMentions(long groupId, long senderId, String text, Room botRoom)
    {
        if (text == null || text.indexOf('@') < 0) return List.of();
        Integer senderRole = first("""
                SELECT role FROM im_group_member WHERE group_id=? AND user_id=? AND status='0'
                """, (r, i) -> r.getInt(1), groupId, senderId);
        boolean canMentionAll = senderRole != null && senderRole <= ImGroupMember.ROLE_ADMIN;
        List<ImFederatedMentionParser.MemberIdentity> identities = mentionMembers(groupId, senderId);
        if (botRoom != null && botRoom.isOwner() && senderRole != null && isShadowId(senderId))
        {
            ImFederatedBot bot = activeBot(botRoom);
            if (bot != null) identities.add(bot.identity(identities));
        }
        return ImFederatedMentionParser.parse(text, senderId, canMentionAll, identities);
    }

    private List<ImFederatedMentionParser.MemberIdentity> mentionMembers(long groupId, long senderId)
    {
        return jdbc.query("""
                SELECT m.user_id, m.group_nickname, u.nick_name, u.user_name, s.display_name, s.federation_id,
                       (s.is_bot AND NOT s.anonymized) AS is_bot
                  FROM im_group_member m
                  LEFT JOIN `sys_user` u ON u.user_id = m.user_id
                  LEFT JOIN im_federation_shadow_user s ON s.user_id = m.user_id
                 WHERE m.group_id=? AND m.status='0' AND m.user_id<>?
                """, (r, i) -> {
            long userId = r.getLong("user_id");
            List<String> handles = new ArrayList<>();
            addHandle(handles, r.getString("group_nickname"));
            addHandle(handles, r.getString("nick_name"));
            addHandle(handles, r.getString("user_name"));
            addHandle(handles, r.getString("display_name"));
            String federationAddress = r.getString("federation_id");
            addHandle(handles, federationAddress);
            if (isShadowId(userId))
            {
                if (federationAddress != null)
                {
                    int at = federationAddress.indexOf('@');
                    if (at > 0) addHandle(handles, federationAddress.substring(0, at));
                }
            }
            else
            {
                // Kizuna 影子身份在资料同步前默认以联邦地址本地段（userId）作为展示名。
                addHandle(handles, Long.toString(userId));
                if (!domain.isEmpty())
                {
                    addHandle(handles, userId + "@" + domain);
                    String nick = r.getString("nick_name");
                    if (nick != null && !nick.isBlank()) addHandle(handles, nick.strip() + "@" + domain);
                    String user = r.getString("user_name");
                    if (user != null && !user.isBlank()) addHandle(handles, user.strip() + "@" + domain);
                }
            }
            return new ImFederatedMentionParser.MemberIdentity(userId, handles, r.getBoolean("is_bot"));
        }, groupId, senderId);
    }

    private static void addHandle(List<String> handles, String value)
    {
        if (value == null) return;
        String stripped = value.strip();
        if (!stripped.isEmpty() && !handles.contains(stripped)) handles.add(stripped);
    }

    private void markUnreadMentionsForMessage(long groupId, long messageId, long senderId, List<ImMentionVO> mentions)
    {
        if (mentions.stream().anyMatch(mention -> mention.getUserId() == ImMentionVO.ALL_USER_ID))
        {
            jdbc.update("""
                    UPDATE im_group_member SET mention_unread=1, update_time=CURRENT_TIMESTAMP(3)
                     WHERE group_id=? AND status='0' AND user_id<>? AND user_id<?
                       AND join_message_id<? AND last_read_message_id<?
                    """, groupId, senderId, SHADOW_USER_START, messageId, messageId);
            return;
        }
        List<Long> localTargets = mentions.stream()
                .map(ImMentionVO::getUserId)
                .filter(id -> id != null && id > 0 && !isShadowId(id) && id != senderId)
                .distinct()
                .toList();
        if (localTargets.isEmpty()) return;
        String placeholders = String.join(",", Collections.nCopies(localTargets.size(), "?"));
        List<Object> params = new ArrayList<>();
        params.add(groupId);
        params.add(messageId);
        params.add(messageId);
        params.addAll(localTargets);
        jdbc.update("""
                UPDATE im_group_member SET mention_unread=1, update_time=CURRENT_TIMESTAMP(3)
                 WHERE group_id=? AND status='0' AND join_message_id<? AND last_read_message_id<?
                   AND user_id IN (""" + placeholders + ")", params.toArray());
    }

    @Transactional(transactionManager = "imTransactionManager")
    Map<String, Object> ackMessage(long groupId, JsonNode request)
    {
        lockGroup(groupId);
        activeOrArchivedRoom(groupId);
        String txn = requiredText(request, "txn_id");
        String address = requiredText(request, "federation_id");
        validateAddress(address, EVENT_ADDRESS);
        long seq = sequence(request);
        Message previous = required(first(MESSAGE_COLUMNS + " WHERE f.group_id=? AND f.txn_id=?", this::message,
                groupId, txn), "待确认消息不存在");
        if (previous.federationId() != null)
        {
            if (!address.equals(previous.federationId()) || previous.seq() != seq)
                throw ImFederationFailure.conflict("回声与已确认消息不一致");
            return messageResponse(previous);
        }
        jdbc.update("UPDATE im_federation_message SET federation_id=?,seq=? WHERE message_id=?", address, seq, previous.messageId());
        ImGroupMessage message = required(messages.selectById(previous.messageId()), "待确认消息不存在");
        publishMessage(message, true);
        return messageResponse(required(messageById(groupId, previous.messageId()), "消息映射不存在"));
    }

    /** 归属站永久拒绝后不会再有回声。编辑、撤回等事件没有对应的待确认消息，忽略即可。 */
    @Transactional(transactionManager = "imTransactionManager")
    void rejectMessage(long groupId, JsonNode request)
    {
        lockGroup(groupId);
        activeOrArchivedRoom(groupId);
        String txn = requiredText(request, "txn_id");
        String code = shorten(requiredText(request, "code"), 64);
        int updated = jdbc.update("""
                UPDATE im_federation_message SET reject_code=?
                 WHERE group_id=? AND txn_id=? AND seq IS NULL AND reject_code IS NULL
                """, code, groupId, txn);
        if (updated == 0) return;
        log.warn("归属站拒绝了群 {} 的消息，错误码 {}", groupId, code);
        Message rejected = first(MESSAGE_COLUMNS + " WHERE f.group_id=? AND f.txn_id=?", this::message, groupId, txn);
        ImGroupMessage message = rejected == null ? null : messages.selectById(rejected.messageId());
        if (message == null || ImGroupBotService.isBotUserId(message.getSenderId())) return;
        ImGroupMessageVO view = ImGroupMessageVO.from(message);
        decorateMessage(view);
        // 未确认的消息只有发送者看得到，拒绝结果也只通知发送者。
        events.publishEvent(new ImGroupMessageCreatedEvent(view, List.of(message.getSenderId())));
    }

    @Transactional(transactionManager = "imTransactionManager")
    Map<String, Object> redactMessage(long groupId, String address, JsonNode request)
    {
        lockGroup(groupId);
        activeOrArchivedRoom(groupId);
        sequence(request);
        requiredText(request, "redact_federation_id");
        Message record = required(messageByAddress(groupId, address), "被撤回消息不存在");
        if (!record.redacted())
        {
            ImGroupMessage message = required(messages.selectById(record.messageId()), "被撤回消息不存在");
            jdbc.update("""
                    UPDATE im_group_message SET msg_type=4,content='',mention_json='',update_time=CURRENT_TIMESTAMP(3)
                     WHERE id=?
                    """, record.messageId());
            jdbc.update("UPDATE im_federation_message SET payload=JSON_OBJECT(),fallback_text='',reply_to='' WHERE message_id=?", record.messageId());
            message.setMsgType(4);
            message.setContent("");
            message.setMentionJson("");
            publishMessage(message, false);
        }
        return messageResponse(required(messageById(groupId, record.messageId()), "消息映射不存在"));
    }

    Map<String, Object> messageList(long groupId, String address, long after, int limit)
    {
        activeOrArchivedRoom(groupId);
        if (!address.isEmpty())
        {
            Message hit = messageByAddress(groupId, address);
            return Map.of("items", hit == null ? List.of() : List.of(messageResponse(hit)), "next_cursor", "", "has_more", false);
        }
        List<Map<String, Object>> rows = jdbc.query(MESSAGE_COLUMNS + """
                 WHERE f.group_id=? AND f.federation_id IS NOT NULL AND f.message_id>?
                 ORDER BY f.message_id LIMIT ?
                """, (r, i) -> messageResponse(message(r, i)), groupId, after, limit + 1);
        return page(rows, limit, "local_message_id");
    }

    Map<String, Object> pollOutbox(String after, int limit, int wait) throws InterruptedException
    {
        long cursor = cursor(after);
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(wait);
        synchronized (outboxSignal)
        {
            // 单个 Kizuna 边车按批顺序消费，下一次拉取时上一批已完成或即将重放。
            // 保存建群时的启停状态，避免本批内排在建群之后的 join/leave 先污染初始快照。
            initializingRoomBots = Map.of();
            for (;;)
            {
                List<Map<String, Object>> rows = jdbc.query("""
                        SELECT * FROM im_federation_outbox WHERE cursor_id>? ORDER BY cursor_id LIMIT ?
                        """, this::outboxRow, cursor, limit + 1);
                boolean hasMore = rows.size() > limit;
                List<Map<String, Object>> page = hasMore ? rows.subList(0, limit) : rows;
                if (!page.isEmpty())
                {
                    Map<Long, Boolean> initial = new LinkedHashMap<>();
                    for (Map<String, Object> event : page)
                    {
                        if ("kizuna.room.federated".equals(event.get("event_type")))
                        {
                            initial.put(Long.valueOf((String) event.get("local_room_id")), BOT_SNAPSHOT_TXN.equals(event.get("txn_id")));
                        }
                    }
                    initializingRoomBots = Map.copyOf(initial);
                    return Map.of("events", page, "next_cursor", page.get(page.size() - 1).get("cursor"), "has_more", hasMore);
                }
                long ms = java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime());
                if (ms <= 0) return Map.of("events", List.of(), "next_cursor", after, "has_more", false);
                // 进程间或重启后的提交也能被下一次查询看到。
                outboxSignal.wait(Math.min(ms, 500L));
            }
        }
    }

    private void append(Room room, long actor, String type, String txn, Map<String, ?> payload, String fallback)
    {
        jdbc.update("UPDATE im_federation_cursor SET last_cursor=last_cursor+1 WHERE id=1");
        Long next = jdbc.queryForObject("SELECT last_cursor FROM im_federation_cursor WHERE id=1", Long.class);
        jdbc.update("""
                INSERT INTO im_federation_outbox(cursor_id,event_id,event_type,group_id,federation_room_id,actor_id,txn_id,payload,fallback_text)
                VALUES (?,?,?,?,?,?,?,?,?)
                """, next, UUID.randomUUID().toString(), type, room.groupId(), room.federationRoomId(), actor, txn,
                encoded(payload), fallback);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization()
        {
            @Override
            public void afterCommit()
            {
                synchronized (outboxSignal)
                {
                    outboxSignal.notifyAll();
                }
            }
        });
    }

    private Map<String, Object> outboxTxn(long groupId, String type, String txn)
    {
        return first("SELECT * FROM im_federation_outbox WHERE group_id=? AND event_type=? AND txn_id=?", this::outboxRow,
                groupId, type, txn);
    }

    private Map<String, Object> outboxRow(ResultSet r, int index) throws SQLException
    {
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("cursor", Long.toString(r.getLong("cursor_id")));
        event.put("event_id", r.getString("event_id"));
        event.put("event_type", r.getString("event_type"));
        event.put("local_room_id", Long.toString(r.getLong("group_id")));
        event.put("federation_room_id", r.getString("federation_room_id"));
        long actor = r.getLong("actor_id");
        event.put("actor_local_user_id", ImGroupBotService.isBotUserId(actor)
                ? ImFederatedBot.localId(r.getString("federation_room_id")) : Long.toString(actor));
        if (r.getString("txn_id") != null) event.put("txn_id", r.getString("txn_id"));
        event.put("payload", parsed(r.getString("payload")));
        event.put("fallback_text", r.getString("fallback_text"));
        event.put("occurred_at", timestamp(r, "occurred_at"));
        return event;
    }

    private void publishMessage(ImGroupMessage message, boolean newMessage)
    {
        long groupId = message.getGroupId();
        if (newMessage)
        {
            groups.updateAfterMessage(groupId, message.getId(), message.getSendTime());
            jdbc.update("""
                    UPDATE im_group_member SET unread_count=unread_count+1, conversation_hidden=0
                     WHERE group_id=? AND status='0' AND user_id<>? AND user_id<? AND join_message_id<?
                    """, groupId, message.getSenderId(), SHADOW_USER_START, message.getId());
            List<ImMentionVO> mentions = ImMentionCodec.parse(message.getMentionJson());
            if (!mentions.isEmpty())
            {
                markUnreadMentionsForMessage(groupId, message.getId(), message.getSenderId(), mentions);
            }
        }
        ImGroupMessageVO view = ImGroupMessageVO.from(message);
        decorateMessage(view);
        List<Long> recipients = messages.selectVisibleMemberIds(groupId, message.getId()).stream().filter(id -> !isShadowId(id)).toList();
        events.publishEvent(new ImGroupMessageCreatedEvent(view, recipients));
    }

    private List<Long> localMembers(long groupId)
    {
        return members.selectActiveMemberIds(groupId).stream().filter(id -> !isShadowId(id)).toList();
    }

    private long resolveUser(String address)
    {
        validateAddress(address, USER_ADDRESS);
        if (domain.equals(addressDomain(address)))
        {
            long id = positiveId(address.substring(0, address.indexOf('@')));
            checkLocalActor(id);
            return id;
        }
        return required(shadowByAddress(address), "影子身份不存在").userId();
    }

    private void checkLocalActor(long userId)
    {
        if (isShadowId(userId)) throw ImFederationFailure.shadowForbidden();
        profile(userId);
    }

    /** 在预览和执行的 IM 事务内锁定群并核对公告修改权限。 */
    void requireFederatedAnnouncementEditor(long groupId, long userId)
    {
        if (isShadowId(userId)) throw ImFederationFailure.shadowForbidden();
        lockGroup(groupId);
        Room room = activeRoom(groupId);
        if (!room.isOwner() || room.isDirect()) throw ImFederationFailure.forbidden("群公告由群归属站管理");
        Long account = first("""
                SELECT user_id FROM sys_user WHERE user_id=? AND status='0' AND del_flag='0' FOR SHARE
                """, (row, index) -> row.getLong(1), userId);
        if (account == null) throw ImFederationFailure.forbidden("仅本站正常登录用户可修改群公告");
        ImGroupMember editor = members.selectMember(groupId, userId);
        if (editor == null || !ImGroupMember.STATUS_ACTIVE.equals(editor.getStatus())
                || !(Objects.equals(editor.getRole(), ImGroupMember.ROLE_OWNER)
                     || Objects.equals(editor.getRole(), ImGroupMember.ROLE_ADMIN)))
            throw ImFederationFailure.forbidden("仅群主和管理员可以修改群公告");
    }

    // 联邦 fallback 中的 @地址用于寻址。引用本站发出的消息时，保留原文中的公开称呼。
    private String quoteSnapshot(Message quoted)
    {
        String text = quoted.fallback();
        if (!isShadowId(quoted.senderId()) && text.contains("@") && (TEXT.equals(quoted.type()) || MEDIA.equals(quoted.type())))
        {
            ImGroupMessage source = messages.selectById(quoted.messageId());
            if (source != null && source.getMsgType() == ImMessageContentValidator.TEXT_MESSAGE_TYPE)
                text = source.getContent();
            else if (source != null && source.getMsgType() == ImMessageContentValidator.QUOTED_MESSAGE_TYPE)
                text = parsed(source.getContent()).path("text").asText(text);
        }
        return shorten(text, 160);
    }

    private String displayName(long userId)
    {
        Shadow shadow = isShadowId(userId) ? shadowById(userId) : null;
        if (shadow != null) return shadow.name();
        String name = first("SELECT COALESCE(NULLIF(nick_name,''),user_name) FROM sys_user WHERE user_id=?",
                (r, i) -> r.getString(1), userId);
        return name == null ? "群成员" : name;
    }

    private ImGroup lockGroup(long groupId)
    {
        required(groups.lockGroup(groupId), "群聊不存在");
        ImGroup group = required(groups.selectById(groupId), "群聊不存在");
        if (!"0".equals(group.getStatus()) || !"0".equals(group.getDelFlag())) throw ImFederationFailure.missing("群聊不存在");
        return group;
    }

    private Room activeRoom(long groupId)
    {
        Room room = activeOrArchivedRoom(groupId);
        if (room.archived()) throw ImFederationFailure.archived();
        return room;
    }

    private Room activeOrArchivedRoom(long groupId)
    {
        return required(findRoom(groupId), "联邦群不存在");
    }

    private Room findRoomByAddress(String address)
    {
        return first("SELECT * FROM im_federation_room WHERE federation_room_id=?", ImFederationStore::room, address);
    }

    private Message messageById(long groupId, long messageId)
    {
        return first(MESSAGE_COLUMNS + " WHERE f.group_id=? AND f.message_id=?", this::message, groupId, messageId);
    }

    private Message messageByAddress(long groupId, String address)
    {
        return first(MESSAGE_COLUMNS + " WHERE f.group_id=? AND f.federation_id=?", this::message, groupId, address);
    }

    private Message message(ResultSet r, int index) throws SQLException
    {
        return new Message(r.getLong("message_id"), r.getLong("group_id"), r.getLong("sender_id"),
                r.getString("federation_id"), r.getObject("seq", Long.class), r.getString("txn_id"),
                r.getString("event_type"), parsed(r.getString("payload")), r.getString("fallback_text"),
                r.getString("reply_to"), r.getString("sender_federation_id"), r.getInt("msg_type") == 4,
                r.getBoolean("edited"), r.getLong("edit_seq"), timestamp(r, "send_time"),
                r.getString("reject_code") != null, r.getString("remote_txn_id"));
    }

    private Shadow shadowByAddress(String address)
    {
        return first("SELECT * FROM im_federation_shadow_user WHERE federation_id=?", ImFederationStore::shadow, address);
    }

    private Shadow shadowById(long id)
    {
        return first("SELECT * FROM im_federation_shadow_user WHERE user_id=?", ImFederationStore::shadow, id);
    }

    private static Shadow shadow(ResultSet r, int index) throws SQLException
    {
        String rawBadges = null;
        try
        {
            rawBadges = r.getString("site_badges");
        }
        catch (SQLException ignored)
        {
            // 测试 stub 或未包含该列的查询安全回退为空列表。
        }
        return new Shadow(r.getLong("user_id"), r.getString("federation_id"), r.getString("display_name"),
                r.getString("avatar_url"), r.getString("avatar_media_id"), r.getString("bio"),
                r.getBoolean("anonymized"), timestamp(r, "updated_at"), r.getBoolean("is_bot"),
                ImSiteBadge.fromJson(BADGE_JSON, rawBadges));
    }

    private static Room room(ResultSet r, int index) throws SQLException
    {
        return new Room(r.getLong("group_id"), r.getString("federation_room_id"), r.getString("owner_domain"),
                r.getString("role"), r.getBoolean("archived"), r.getString("kind"));
    }

    private Map<String, Object> privacy(long userId)
    {
        ImFederationPreferenceService.Preferences values = preferences.get(userId);
        return Map.of("allow_federated_dm", values.allowFederatedDm(),
                "share_read_receipts", values.shareReadReceipts(), "share_presence", values.sharePresence());
    }

    private static Map<String, Object> roomResponse(ImGroup group, Room room)
    {
        return room == null ? Map.of("local_room_id", Long.toString(group.getId()), "name", group.getGroupName(),
                "kind", "group", "federated", false, "role", "none", "read_only", false)
                : roomResponse(group.getGroupName(), room);
    }

    private static Map<String, Object> roomResponse(String name, Room room)
    {
        Map<String, Object> result = new LinkedHashMap<>(Map.of("local_room_id", room.groupId().toString(),
                "federation_room_id", room.federationRoomId(), "owner_domain", room.ownerDomain(), "name", name,
                "kind", room.kind(), "role", room.role(), "federated", !room.archived(), "read_only", room.isReadOnly()));
        if (room.isOwner() && !room.isDirect()) result.put("access", BOT_ACCESS);
        return result;
    }

    private static Map<String, Object> mirrorResponse(String name, Room room, String updated)
    {
        return Map.of("local_room_id", room.groupId().toString(), "federation_room_id", room.federationRoomId(),
                "owner_domain", room.ownerDomain(), "name", name, "kind", room.kind(), "read_only", room.archived(), "updated_at", updated);
    }

    private static Map<String, Object> shadowResponse(Shadow s)
    {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("local_user_id", Long.toString(s.userId()));
        result.put("federation_id", s.address());
        result.put("display_name", s.name());
        result.put("avatar_url", s.avatar());
        result.put("avatar_media_id", s.avatarMediaId());
        result.put("bio", s.bio());
        result.put("can_login", false);
        result.put("anonymized", s.anonymized());
        result.put("is_bot", s.bot());
        result.put("updated_at", s.updatedAt());
        List<Map<String, String>> badges = ImSiteBadge.toAdapterList(s.badges());
        if (!badges.isEmpty()) result.put("badges", badges);
        return result;
    }

    private Map<String, Object> memberResponse(long userId, String address, ImGroupMember member)
    {
        Shadow shadow = isShadowId(userId) ? shadowById(userId) : null;
        return memberResponse(userId, isShadowId(userId) ? address : null, member == null ? 3 : member.getRole(),
                member != null && "0".equals(member.getStatus()), member != null && Boolean.TRUE.equals(member.getMuted()),
                shadow != null && shadow.bot() && !shadow.anonymized());
    }

    private static Map<String, Object> memberResponse(long userId, String address, int role, boolean active, boolean muted, boolean bot)
    {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("local_user_id", Long.toString(userId));
        if (address != null) result.put("federation_id", address);
        result.put("is_shadow", address != null);
        if (bot) result.put("is_bot", true);
        result.put("role", switch (role) { case 1 -> "owner"; case 2 -> "admin"; default -> "member"; });
        result.put("active", active);
        result.put("muted", muted);
        return result;
    }

    private static int roleValue(String role)
    {
        return switch (role) { case "owner" -> 1; case "admin" -> 2; default -> 3; };
    }

    private Map<String, Object> messageResponse(Message m)
    {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("local_message_id", Long.toString(m.messageId()));
        result.put("local_room_id", Long.toString(m.groupId()));
        result.put("federation_id", m.federationId());
        result.put("seq", m.seq());
        result.put("sender_local_user_id", ImGroupBotService.isBotUserId(m.senderId())
                ? ImFederatedBot.localId(activeOrArchivedRoom(m.groupId()).federationRoomId()) : Long.toString(m.senderId()));
        if (m.senderFederationId() != null) result.put("sender_federation_id", m.senderFederationId());
        result.put("event_type", m.type());
        result.put("content", m.content());
        result.put("fallback_text", m.fallback());
        if (!m.replyTo().isEmpty()) result.put("reply_to_federation_id", m.replyTo());
        if (m.txn() != null) result.put("txn_id", m.txn());
        result.put("edited", m.edited() && !m.redacted());
        result.put("redacted", m.redacted());
        result.put("created_at", m.createdAt());
        return result;
    }

    private static Map<String, Object> page(List<Map<String, Object>> rows, int limit, String cursorField)
    {
        boolean more = rows.size() > limit;
        List<Map<String, Object>> page = more ? rows.subList(0, limit) : rows;
        return Map.of("items", page, "has_more", more,
                "next_cursor", more ? page.get(page.size() - 1).get(cursorField) : "");
    }

    static long cursor(String cursor)
    {
        return cursor.isEmpty() ? 0 : positiveId(cursor);
    }

    static long positiveId(String id)
    {
        try
        {
            long result = Long.parseLong(id);
            if (result > 0) return result;
        }
        catch (NumberFormatException ignored) { /* 交给契约统一报错。 */ }
        throw ImFederationFailure.invalid("本地 ID 或游标无效");
    }

    static String requiredText(JsonNode request, String field)
    {
        JsonNode v = request.path(field);
        if (!v.isTextual() || v.asText().isBlank()) throw ImFederationFailure.invalid("缺少 " + field);
        return v.asText();
    }

    private static long sequence(JsonNode request)
    {
        JsonNode seq = request.path("seq");
        if (!seq.isIntegralNumber() || !seq.canConvertToLong() || seq.asLong() <= 0)
            throw ImFederationFailure.invalid("联邦序号无效");
        return seq.asLong();
    }

    private static void validateAddress(String address, Pattern format)
    {
        if (!format.matcher(address).matches()) throw ImFederationFailure.invalid("联邦 ID 格式无效");
    }

    private static String addressDomain(String address) { return address.substring(address.lastIndexOf('@') + 1); }

    public static boolean isShadowId(long userId) { return userId >= SHADOW_USER_START; }

    private static String shorten(String v, int limit)
    {
        return v.codePointCount(0, v.length()) <= limit ? v : v.substring(0, v.offsetByCodePoints(0, limit));
    }

    private static String timestamp(ResultSet r, String field) throws SQLException
    {
        return r.getTimestamp(field).toInstant().toString();
    }

    private <T> T first(String sql, RowMapper<T> mapper, Object... args)
    {
        return jdbc.query(sql, mapper, args).stream().findFirst().orElse(null);
    }

    private static <T> T required(T value, String message)
    {
        if (value == null) throw ImFederationFailure.missing(message);
        return value;
    }

    private String encoded(Object value)
    {
        return encoded(json, value);
    }

    private static String encoded(ObjectMapper mapper, Object value)
    {
        try { return mapper.writeValueAsString(value); }
        catch (JsonProcessingException e) { throw new IllegalStateException("联邦 JSON 序列化失败", e); }
    }

    private JsonNode parsed(String value)
    {
        try { return json.readTree(value); }
        catch (JsonProcessingException e) { throw ImFederationFailure.invalid("联邦 JSON 无效"); }
    }
}
