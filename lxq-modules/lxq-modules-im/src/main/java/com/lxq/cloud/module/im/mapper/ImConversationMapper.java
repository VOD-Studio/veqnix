package com.lxq.cloud.module.im.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lxq.cloud.module.im.entity.ImConversation;
import com.lxq.cloud.module.im.vo.ImConversationVO;
import com.lxq.cloud.module.im.vo.ImUnreadCount;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 一对一会话 Mapper。
 *
 * @author lxq
 */
public interface ImConversationMapper extends BaseMapper<ImConversation>
{
    @Options(useGeneratedKeys = true, keyProperty = "id")
    @org.apache.ibatis.annotations.Insert("""
            INSERT INTO im_conversation
                (user_a_id, user_b_id, user_a_unread_count, user_b_unread_count, status, del_flag)
            VALUES
                (#{userAId}, #{userBId}, 0, 0, '0', '0')
            ON DUPLICATE KEY UPDATE id = LAST_INSERT_ID(id)
            """)
    int insertOrGetId(ImConversation conversation);

    @Select("""
            SELECT c.id
              FROM im_conversation c
             WHERE c.user_a_id = #{userAId}
               AND c.user_b_id = #{userBId}
             LIMIT 1
            """)
    Long selectIdByUsers(@Param("userAId") Long userAId, @Param("userBId") Long userBId);

    String CONVERSATION_VIEW = """
            SELECT c.id AS conversation_id,
                   CASE WHEN c.user_a_id = #{userId} THEN c.user_b_id ELSE c.user_a_id END AS peer_user_id,
                   u.user_name AS peer_user_name,
                   u.nick_name AS peer_nick_name,
                   COALESCE(NULLIF(r.remark, ''), NULLIF(u.nick_name, ''), u.user_name) AS peer_remark,
                   u.avatar AS peer_avatar,
                   (u.user_type = '01') AS peer_bot,
                   EXISTS (SELECT 1 FROM sys_user_social s WHERE s.user_id = u.user_id AND s.provider IN ('qq', 'qqandroid')) AS qq_bound,
                   m.id AS last_message_id,
                   m.sender_id AS last_sender_id,
                   m.content AS last_message_content,
                   m.msg_type AS last_message_type,
                   m.msg_status AS last_message_status,
                   m.send_time AS last_message_time,
                   CASE WHEN c.user_a_id = #{userId}
                        THEN c.user_a_pinned_at ELSE c.user_b_pinned_at END AS pinned_at,
                   CASE WHEN c.user_a_id = #{userId}
                        THEN c.user_a_notify_muted ELSE c.user_b_notify_muted END AS notify_muted,
                   CASE WHEN c.user_a_id = #{userId}
                        THEN c.user_a_unread_count ELSE c.user_b_unread_count END AS unread_count
              FROM im_conversation c
              JOIN `sys_user` u
                ON u.user_id = CASE WHEN c.user_a_id = #{userId} THEN c.user_b_id ELSE c.user_a_id END
              LEFT JOIN im_friend_remark r
                ON r.owner_user_id = #{userId}
               AND r.friend_user_id = u.user_id
              LEFT JOIN im_message m ON m.id = (
                  SELECT msg.id
                    FROM im_message msg
                   WHERE msg.conversation_id = c.id
                     AND msg.id <= c.last_message_id
                     AND msg.del_flag = '0'
                     AND (msg.sender_id <> #{userId} OR msg.sender_hidden = 0)
                     AND (msg.receiver_id <> #{userId} OR msg.receiver_hidden = 0)
                   ORDER BY msg.id DESC
                   LIMIT 1
              )
             WHERE (c.user_a_id = #{userId} OR c.user_b_id = #{userId})
               AND c.status = '0'
               AND c.del_flag = '0'
               AND u.status = '0'
               AND u.del_flag = '0'
            """;

    String VISIBLE_TO_USER = """
               AND CASE WHEN c.user_a_id = #{userId} THEN c.user_a_hidden ELSE c.user_b_hidden END = 0
            """;

    @Select(CONVERSATION_VIEW + VISIBLE_TO_USER + """
             ORDER BY COALESCE(m.send_time, c.create_time) DESC, c.id DESC
            """)
    List<ImConversationVO> selectConversationList(@Param("userId") Long userId);

    @Select(CONVERSATION_VIEW + VISIBLE_TO_USER + """
               AND m.receiver_id = #{userId} AND m.sender_id = u.user_id
               AND m.msg_status < 2 AND m.msg_type <> 4
               AND CASE WHEN c.user_a_id = #{userId} THEN c.user_a_unread_count ELSE c.user_b_unread_count END > 0
             ORDER BY m.send_time DESC, m.id DESC LIMIT 32
            """)
    List<ImConversationVO> selectNotificationPreviews(@Param("userId") Long userId);

    @Select(CONVERSATION_VIEW + " AND c.id = #{conversationId}")
    ImConversationVO selectConversationForUser(@Param("userId") Long userId, @Param("conversationId") Long conversationId);

    /** 已停用或删除的对端不展示在会话映射中，其未读仍计入总数。 */
    @Select("""
            SELECT c.id,
                   CASE WHEN c.user_a_id = #{userId} THEN c.user_a_unread_count
                        ELSE c.user_b_unread_count END AS unread_count,
                   CASE WHEN c.user_a_id = #{userId} THEN c.user_a_notify_muted
                        ELSE c.user_b_notify_muted END AS notify_muted,
                   u.user_id IS NOT NULL AS visible
              FROM im_conversation c
              LEFT JOIN `sys_user` u
                ON u.user_id = CASE WHEN c.user_a_id = #{userId} THEN c.user_b_id ELSE c.user_a_id END
               AND u.status = '0' AND u.del_flag = '0'
             WHERE (c.user_a_id = #{userId} OR c.user_b_id = #{userId})
               AND c.status = '0'
               AND c.del_flag = '0'
            """ + VISIBLE_TO_USER + """
             ORDER BY COALESCE(c.last_message_time, c.create_time) DESC, c.id DESC
            """)
    List<ImUnreadCount> selectUnreadCounts(@Param("userId") Long userId);

    @Update("""
            UPDATE im_conversation
               SET user_a_hidden = CASE WHEN user_a_id = #{userId} THEN #{hidden} ELSE user_a_hidden END,
                   user_b_hidden = CASE WHEN user_b_id = #{userId} THEN #{hidden} ELSE user_b_hidden END
             WHERE id = #{conversationId}
               AND status = '0'
               AND del_flag = '0'
               AND ((user_a_id = #{userId} AND user_a_hidden <> #{hidden})
                    OR (user_b_id = #{userId} AND user_b_hidden <> #{hidden}))
            """)
    int setHiddenForUser(@Param("conversationId") Long conversationId, @Param("userId") Long userId,
                         @Param("hidden") boolean hidden);

    @Update("""
            UPDATE im_conversation
               SET user_a_pinned_at = CASE WHEN user_a_id = #{userId}
                       THEN IF(#{pinned}, CURRENT_TIMESTAMP(3), NULL) ELSE user_a_pinned_at END,
                   user_b_pinned_at = CASE WHEN user_b_id = #{userId}
                       THEN IF(#{pinned}, CURRENT_TIMESTAMP(3), NULL) ELSE user_b_pinned_at END
             WHERE id = #{conversationId}
               AND status = '0'
               AND del_flag = '0'
               AND ((user_a_id = #{userId} AND (user_a_pinned_at IS NULL) = #{pinned})
                    OR (user_b_id = #{userId} AND (user_b_pinned_at IS NULL) = #{pinned}))
            """)
    int setPinnedForUser(@Param("conversationId") Long conversationId, @Param("userId") Long userId,
                         @Param("pinned") boolean pinned);

    @Update("""
            UPDATE im_conversation
               SET user_a_notify_muted = CASE WHEN user_a_id = #{userId} THEN #{muted} ELSE user_a_notify_muted END,
                   user_b_notify_muted = CASE WHEN user_b_id = #{userId} THEN #{muted} ELSE user_b_notify_muted END
             WHERE id = #{conversationId}
               AND status = '0'
               AND del_flag = '0'
               AND ((user_a_id = #{userId} AND user_a_notify_muted <> #{muted})
                    OR (user_b_id = #{userId} AND user_b_notify_muted <> #{muted}))
            """)
    int setNotifyMutedForUser(@Param("conversationId") Long conversationId, @Param("userId") Long userId,
                              @Param("muted") boolean muted);

    @Update("""
            UPDATE im_conversation
               SET last_message_time = CASE
                       WHEN last_message_id IS NULL OR last_message_id < #{messageId}
                       THEN #{sendTime} ELSE last_message_time END,
                   last_message_id = CASE
                       WHEN last_message_id IS NULL OR last_message_id < #{messageId}
                       THEN #{messageId} ELSE last_message_id END,
                   user_a_unread_count = user_a_unread_count
                       + CASE WHEN user_a_id = #{receiverId} THEN 1 ELSE 0 END,
                   user_b_unread_count = user_b_unread_count
                       + CASE WHEN user_b_id = #{receiverId} THEN 1 ELSE 0 END,
                   user_a_hidden = 0,
                   user_b_hidden = 0,
                   update_time = CURRENT_TIMESTAMP(3)
             WHERE id = #{conversationId}
               AND (user_a_id = #{receiverId} OR user_b_id = #{receiverId})
               AND status = '0'
               AND del_flag = '0'
            """)
    int updateAfterMessage(@Param("conversationId") Long conversationId,
                           @Param("messageId") Long messageId,
                           @Param("receiverId") Long receiverId,
                           @Param("sendTime") LocalDateTime sendTime);

    @Update("""
            UPDATE im_conversation
               SET user_a_unread_count = CASE WHEN user_a_id = #{userId} THEN 0 ELSE user_a_unread_count END,
                   user_b_unread_count = CASE WHEN user_b_id = #{userId} THEN 0 ELSE user_b_unread_count END,
                   update_time = CURRENT_TIMESTAMP(3)
             WHERE id = #{conversationId}
               AND (user_a_id = #{userId} OR user_b_id = #{userId})
               AND status = '0'
               AND del_flag = '0'
            """)
    int clearUnread(@Param("conversationId") Long conversationId, @Param("userId") Long userId);

    @Update("""
            UPDATE im_conversation
               SET user_a_unread_count = CASE WHEN user_a_id = #{userId}
                        THEN GREATEST(0, CAST(user_a_unread_count AS SIGNED) - 1) ELSE user_a_unread_count END,
                   user_b_unread_count = CASE WHEN user_b_id = #{userId}
                        THEN GREATEST(0, CAST(user_b_unread_count AS SIGNED) - 1) ELSE user_b_unread_count END
             WHERE id = #{conversationId}
               AND status = '0'
               AND del_flag = '0'
               AND (user_a_id = #{userId} OR user_b_id = #{userId})
            """)
    int decrementUnread(@Param("conversationId") Long conversationId, @Param("userId") Long userId);
}
