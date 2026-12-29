package com.lxq.cloud.module.im.group.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 群成员展示对象（含已退出成员，供历史消息昵称映射与管理抽屉共用）。
 *
 * @author lxq
 */
@Data
public class ImGroupMemberVO
{
    private Long userId;

    private String userName;

    private String nickName;

    /** 当前查看者为该成员设置的备注；未设置时回退成员昵称。 */
    private String remark;

    /** 即使备注恰好等于平台昵称，也应当优先于群昵称。 */
    private boolean customRemark;

    private String avatar;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String federationId;

    /** 该成员在本群的昵称（空串为未设置；仅次于查看者个人备注） */
    private String groupNickname;

    /** 兼容旧版客户端。头像框来源改为个人外观，此字段始终为空。 */
    @Deprecated
    @JsonInclude(JsonInclude.Include.ALWAYS)
    private final String avatarFrame = "";

    /** 角色（1群主 2管理员 3普通成员） */
    private Integer role;

    /** 成员状态（0在群 1已退出/被移出） */
    private String status;

    /** 是否被禁言（禁言期间不能发群消息） */
    private Boolean muted;

    /** 定时禁言截止时间（永久禁言或未禁言时为 null）。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss.SSS")
    private LocalDateTime mutedUntil;

    /** 禁言原因（本地或跨站同步）。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String muteReason;

    /** 来源站点自定义身份徽标（本站或跨站成员，如超管、论坛管理员、站长等）。 */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private List<ImSiteBadge> siteBadges;

    private boolean online;

    /** 本群机器人在归属站使用 -2，在镜像站使用影子用户 ID。 */
    private boolean bot;

    /** 统一全局机器人对应的真实 sys_user ID（供群成员头像直达私聊/资料卡）。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Long globalBotUserId;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss.SSS")
    private LocalDateTime joinTime;
}
