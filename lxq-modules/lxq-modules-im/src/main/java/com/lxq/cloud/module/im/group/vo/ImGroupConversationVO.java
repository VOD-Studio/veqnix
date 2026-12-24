package com.lxq.cloud.module.im.group.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 当前用户视角的群会话摘要（门户会话列表混排数据源）。
 *
 * @author lxq
 */
@Data
public class ImGroupConversationVO
{
    /** 会话类型标识：前端与单聊区分的固定值 */
    private String chatType = "group";

    private Long groupId;

    private String groupName;

    private String groupAvatar;

    /**
     * 默认头像数据源：在群成员头像集合（最多 9 个，群主优先、按角色与入群时间排序，
     * 跳过未设置头像的成员；无任何成员头像时前端回退首字彩色头像）——微信式九宫格。
     */
    private List<String> memberAvatarList;

    /** SQL 原始 GROUP_CONCAT 串（service 层拆分进 memberAvatarList 后清空，不出参） */
    @JsonIgnore
    private String memberAvatars;

    private Integer memberCount;

    /** 本人在群内的角色（1群主 2管理员 3普通成员） */
    private Integer myRole;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private ImGroupFederationVO federation;

    /** 跨站私聊对端影子用户 ID（仅 federation.kind=direct 时有值，供前端全局备注映射与资料卡打开） */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Long directPeerUserId;

    /** 跨站私聊对端联邦地址（仅 federation.kind=direct 时有值） */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String directPeerFederationId;

    /** 跨站私聊对端实时在线态（仅 federation.kind=direct 时返回，供左侧会话列表直接展示） */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Boolean online;

    /** 本人是否被禁言（禁言期间前端禁用输入区） */
    private Boolean muted;

    /** "有人@我"未读标记（被 @ 后置位，进群已读时清除；会话列表红字提示） */
    private Boolean mentionUnread;

    private String announcementPreview = "";

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss.SSS")
    private LocalDateTime announcementUpdatedAt;

    private boolean announcementUnread;

    private boolean announcementHidden;

    private boolean pinsHidden;

    private Long lastMessageId;

    private Long lastSenderId;

    /** 最后一条消息发送者昵称（列表预览"张三：消息"） */
    private String lastSenderNickName;

    /** 最后一条消息内容；入群水位之后的消息才返回，否则 null（防新成员预览泄露） */
    private String lastMessageContent;

    private Integer lastMessageType;

    @JsonIgnore
    private String lastMessageMentionJson;

    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private List<ImMentionVO> lastMessageMentionList;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss.SSS")
    private LocalDateTime lastMessageTime;

    /** 建群时间：无消息群的列表排序兜底（前端按 lastMessageTime || createTime 混排） */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss.SSS")
    private LocalDateTime createTime;

    @JsonInclude(JsonInclude.Include.ALWAYS)
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss.SSS")
    private LocalDateTime pinnedAt;

    /** 本人是否开启免打扰；未读照常累计，只是不主动提醒（被 @ 时除外）。与禁言 muted 无关。 */
    private boolean notifyMuted;

    private Integer unreadCount;
}
