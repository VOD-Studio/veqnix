package com.lxq.cloud.module.im.group.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 群变更事件 WS 帧载荷（group_event）。
 *
 * <p>action 取值：created / member_joined / member_removed / member_left /
 * admin_granted / admin_revoked / renamed / avatar_updated / owner_transferred / dissolved / messages_read。</p>
 *
 * @author lxq
 */
@Data
public class ImGroupEventVO
{
    /** 建群 */
    public static final String ACTION_CREATED = "created";

    /** 成员被拉入群 */
    public static final String ACTION_MEMBER_JOINED = "member_joined";

    /** 成员被移出群 */
    public static final String ACTION_MEMBER_REMOVED = "member_removed";

    /** 成员主动退群 */
    public static final String ACTION_MEMBER_LEFT = "member_left";

    /** 设为管理员 */
    public static final String ACTION_ADMIN_GRANTED = "admin_granted";

    /** 取消管理员 */
    public static final String ACTION_ADMIN_REVOKED = "admin_revoked";

    /** 群名变更 */
    public static final String ACTION_RENAMED = "renamed";

    /** 群头像变更 */
    public static final String ACTION_AVATAR_UPDATED = "avatar_updated";

    /** 群主转让（原群主退群触发） */
    public static final String ACTION_OWNER_TRANSFERRED = "owner_transferred";

    /** 成员被禁言 */
    public static final String ACTION_MEMBER_MUTED = "member_muted";

    /** 成员解除禁言 */
    public static final String ACTION_MEMBER_UNMUTED = "member_unmuted";

    /** 群解散 */
    public static final String ACTION_DISSOLVED = "dissolved";

    /** 有成员推进已读水位，通知消息作者刷新回执。 */
    public static final String ACTION_MESSAGES_READ = "messages_read";

    /** 成员更新本人群昵称/头像挂件（2026-12-09 群协作），成员名录缓存失效。 */
    public static final String ACTION_MEMBER_IDENTITY_UPDATED = "member_identity_updated";

    public static final String ACTION_FEDERATION_CHANGED = "federation_changed";
    public static final String ACTION_MESSAGE_UPDATED = "message_updated";

    public static final String ACTION_ANNOUNCEMENT_UPDATED = "announcement_updated";
    public static final String ACTION_PIN_ADDED = "pin_added";
    public static final String ACTION_PIN_REMOVED = "pin_removed";
    public static final String ACTION_BOT_UPDATED = "bot_updated";

    private Long groupId;

    private String action;

    private Long actorUserId;

    private String actorNickName;

    /** 动作涉及的成员（被拉入/被踢/被设管理员/新群主等），无则 null */
    private Long memberUserId;

    private String memberNickName;

    private String groupName;

    private String groupAvatar;

    private Integer memberCount;

    private String announcement;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss.SSS")
    private LocalDateTime announcementUpdatedAt;

    private ImGroupPinnedMessageVO pinnedMessage;

    private Long messageId;

    private ImGroupMessageVO updatedMessage;

    private Boolean active;

    private Long ttlMs;

    /** 其他站点正在生成的消息（federation_draft）。正式消息带相同的 federationTxnId。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Draft draft;

    /** 草稿正文是到目前为止的全文，rev 递增，旧版本应丢弃。 */
    public record Draft(String txnId, long rev, String content) {}

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss.SSS")
    private LocalDateTime time;
}
