package com.lxq.cloud.module.im.group.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lxq.cloud.module.im.group.entity.ImGroup;
import com.lxq.cloud.module.im.group.vo.ImGroupConversationVO;
import com.lxq.cloud.module.im.vo.ImUnreadCount;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

/**
 * IM 群会话 Mapper。
 *
 * @author lxq
 */
public interface ImGroupMapper extends BaseMapper<ImGroup>
{
    /**
     * 锁定群行（成员变更事务的第一条语句）：同群的拉人/踢人/退群/转让/解散串行执行，
     * 杜绝成员数漂移、超员与转让竞态。加锁顺序与发消息一致（先群行后成员行），不会互相死锁。
     */
    @Select("SELECT id FROM im_group WHERE id = #{groupId} FOR UPDATE")
    Long lockGroup(@Param("groupId") Long groupId);

    /** 联邦待确认消息已分配本地 ID，新成员的加入水位也必须覆盖这些消息。 */
    @Select("SELECT COALESCE(MAX(id), 0) FROM im_group_message WHERE group_id = #{groupId}")
    long selectJoinWatermark(@Param("groupId") Long groupId);

    /** 撤回只传消息 ID：按消息定位群，锁群行而不先锁消息行。 */
    @Select("""
            SELECT g.id
              FROM im_group g
              JOIN im_group_message m ON m.group_id = g.id
             WHERE m.id = #{messageId}
             FOR UPDATE OF g
            """)
    Long lockGroupByMessageId(@Param("messageId") Long messageId);

    @Update("""
            UPDATE im_group
               SET announcement = #{content},
                   announcement_updated_by = #{updatedBy},
                   announcement_updated_at = #{updatedAt}
             WHERE id = #{groupId}
            """)
    int updateAnnouncement(@Param("groupId") Long groupId, @Param("content") String content,
                           @Param("updatedBy") Long updatedBy, @Param("updatedAt") LocalDateTime updatedAt);

    /**
     * 我的群会话列表：JOIN 成员行取本人角色/未读/入群水位，JOIN 最后消息出预览。
     * 预览仅取本人入群水位之后且在个人视图可见的最近消息。
     */
    String CONVERSATION_VIEW = """
            SELECT g.id AS group_id,
                   g.group_name,
                   g.group_avatar,
                   g.member_count,
                   m.role AS my_role,
                   (m.muted AND (m.federation_muted_until IS NULL OR m.federation_muted_until > CURRENT_TIMESTAMP(3))) AS muted,
                   m.mention_unread AS mention_unread,
                   m.announcement_hidden,
                   m.pins_hidden,
                   LEFT(REPLACE(REPLACE(REPLACE(g.announcement, CHAR(13, 10 USING utf8mb4), ' '),
                        CHAR(13 USING utf8mb4), ' '), CHAR(10 USING utf8mb4), ' '), 120) AS announcement_preview,
                   g.announcement_updated_at,
                   (g.announcement <> '' AND g.announcement_updated_at IS NOT NULL
                       AND (m.announcement_read_at IS NULL OR m.announcement_read_at < g.announcement_updated_at))
                       AS announcement_unread,
                   (SELECT SUBSTRING_INDEX(GROUP_CONCAT(mu.avatar
                        ORDER BY mm.role ASC, mm.join_time ASC SEPARATOR ','), ',', 9)
                      FROM im_group_member mm
                      JOIN `sys_user` mu ON mu.user_id = mm.user_id
                       AND mu.avatar IS NOT NULL AND mu.avatar <> ''
                     WHERE mm.group_id = g.id AND mm.status = '0') AS member_avatars,
                   gm.id AS last_message_id,
                   gm.sender_id AS last_sender_id,
                   COALESCE(NULLIF(r.remark, ''), NULLIF(sm.group_nickname, ''), NULLIF(su.nick_name, ''), NULLIF(ss.display_name, ''), ss.federation_id) AS last_sender_nick_name,
                   gm.content AS last_message_content,
                   gm.msg_type AS last_message_type,
                   gm.mention_json AS last_message_mention_json,
                   CASE WHEN g.last_message_id <= m.join_message_id THEN g.last_message_time
                        ELSE gm.send_time END AS last_message_time,
                   g.create_time,
                   m.pinned_at,
                   m.notify_muted,
                   m.unread_count
              FROM im_group_member m
              JOIN im_group g ON g.id = m.group_id AND g.status = '0' AND g.del_flag = '0'
              LEFT JOIN im_group_message gm ON gm.id = (
                  SELECT msg.id
                    FROM im_group_message msg
                    LEFT JOIN im_federation_message fm ON fm.message_id = msg.id
                   WHERE msg.group_id = g.id
                     AND msg.id > m.join_message_id
                     AND msg.id <= g.last_message_id
                     AND msg.del_flag = '0'
                     AND (fm.message_id IS NULL OR fm.federation_id IS NOT NULL)
                     AND (msg.sender_id <> #{userId} OR msg.sender_hidden = 0)
                     AND NOT EXISTS (SELECT 1 FROM im_group_message_hidden h
                                      WHERE h.message_id = msg.id AND h.user_id = #{userId})
                   ORDER BY msg.id DESC
                   LIMIT 1
              )
              LEFT JOIN im_group_member sm ON sm.group_id = g.id AND sm.user_id = gm.sender_id
              LEFT JOIN `sys_user` su ON su.user_id = gm.sender_id
              LEFT JOIN im_federation_shadow_user ss ON ss.user_id = gm.sender_id
              LEFT JOIN im_friend_remark r
                ON r.owner_user_id = #{userId}
               AND r.friend_user_id = gm.sender_id
             WHERE m.user_id = #{userId}
               AND m.status = '0'
            """;

    String CONVERSATION_ORDER = """
             COALESCE(gm.send_time, CASE WHEN g.last_message_id <= m.join_message_id
                                                THEN g.last_message_time END, g.create_time) DESC, g.id DESC
            """;

    @Select(CONVERSATION_VIEW + """
               AND m.conversation_hidden = 0
             ORDER BY m.pinned_at DESC,
            """ + CONVERSATION_ORDER)
    List<ImGroupConversationVO> selectGroupConversationList(@Param("userId") Long userId);

    @Select(CONVERSATION_VIEW + """
               AND m.conversation_hidden = 0 AND m.unread_count > 0
               AND gm.id > COALESCE(m.last_read_message_id, 0)
               AND gm.sender_id <> #{userId} AND gm.msg_type NOT IN (4, 12)
             ORDER BY gm.send_time DESC, gm.id DESC LIMIT 32
            """)
    List<ImGroupConversationVO> selectNotificationPreviews(@Param("userId") Long userId);

    @Select(CONVERSATION_VIEW + " ORDER BY " + CONVERSATION_ORDER)
    List<ImGroupConversationVO> selectGroupContacts(@Param("userId") Long userId);

    @Select(CONVERSATION_VIEW + """
               AND g.id = #{groupId}
            """)
    ImGroupConversationVO selectGroupConversation(@Param("userId") Long userId, @Param("groupId") Long groupId);

    @Select("""
            SELECT g.id, m.unread_count, m.notify_muted, m.mention_unread, TRUE AS visible
              FROM im_group_member m
              JOIN im_group g ON g.id = m.group_id AND g.status = '0' AND g.del_flag = '0'
             WHERE m.user_id = #{userId}
               AND m.status = '0'
               AND m.conversation_hidden = 0
             ORDER BY COALESCE(g.last_message_time, g.create_time) DESC, g.id DESC
            """)
    List<ImUnreadCount> selectUnreadCounts(@Param("userId") Long userId);

    /** 本人创建且存续的群数量（建群限额校验用）。 */
    @Select("""
            SELECT COUNT(*)
              FROM im_group
             WHERE owner_id = #{userId}
               AND status = '0'
               AND del_flag = '0'
            """)
    int countOwnedGroups(@Param("userId") Long userId);

    /** 发消息后更新最后消息指针（id 守卫：仅新消息 id 更大时推进，防并发乱序回退）。 */
    @Update("""
            UPDATE im_group
               SET last_message_time = CASE
                       WHEN last_message_id IS NULL OR last_message_id < #{messageId}
                       THEN #{sendTime} ELSE last_message_time END,
                   last_message_id = CASE
                       WHEN last_message_id IS NULL OR last_message_id < #{messageId}
                       THEN #{messageId} ELSE last_message_id END,
                   update_time = CURRENT_TIMESTAMP(3)
             WHERE id = #{groupId}
               AND status = '0'
               AND del_flag = '0'
            """)
    int updateAfterMessage(@Param("groupId") Long groupId,
                           @Param("messageId") Long messageId,
                           @Param("sendTime") LocalDateTime sendTime);

    /** 成员数冗余列增减（成员变更同事务调用）。 */
    @Update("""
            UPDATE im_group
               SET member_count = member_count + #{delta},
                   update_time = CURRENT_TIMESTAMP(3)
             WHERE id = #{groupId}
            """)
    int adjustMemberCount(@Param("groupId") Long groupId, @Param("delta") int delta);
}
