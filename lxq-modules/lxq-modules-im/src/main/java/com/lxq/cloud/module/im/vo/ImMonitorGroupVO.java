package com.lxq.cloud.module.im.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 管理端群聊审计行：群信息 + 群主展示信息 + 活跃统计。
 *
 * @author lxq
 */
@Data
public class ImMonitorGroupVO
{
    private Long groupId;

    private String groupName;

    private String groupAvatar;

    /**
     * 默认头像数据源：在群成员头像集合（最多 9 个，群主优先、按角色与入群时间排序，
     * 跳过未设置头像的成员）——group_avatar 未设置时前端渲染微信式九宫格，
     * 与门户 GroupAvatar 同策略；连成员头像都没有时回退首字彩色头像。
     */
    private List<String> memberAvatarList;

    /** SQL 原始 GROUP_CONCAT 串（service 层拆分进 memberAvatarList 后清空，不出参） */
    @JsonIgnore
    private String memberAvatars;

    private Long ownerId;

    private String ownerNickName;

    /** 当前在群成员数（冗余列直读） */
    private Integer memberCount;

    /** 群消息总数（含撤回占位行） */
    private Integer messageCount;

    private String lastMessageContent;

    private Integer lastMessageType;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss.SSS")
    private LocalDateTime lastMessageTime;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss.SSS")
    private LocalDateTime createTime;

    /** 群状态（0正常 1已解散）；解散群照常展示留痕 */
    private String status;
}
