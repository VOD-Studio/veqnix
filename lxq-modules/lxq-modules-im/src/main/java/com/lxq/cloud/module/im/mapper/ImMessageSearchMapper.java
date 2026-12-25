package com.lxq.cloud.module.im.mapper;

import com.lxq.cloud.module.im.vo.ImSearchHitVO;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 跨会话搜索。单聊和群聊各查一页后由服务层合并，游标按 (send_time, 来源, id) 倒序。
 *
 * <p>可见范围与各会话的历史记录一致：不含本人删除的消息、入群前的消息、撤回的消息和仍在等待跨站确认的他人消息。
 * 从列表移除的会话仍保留记录，因此也在搜索范围内。</p>
 */
public interface ImMessageSearchMapper
{
    /** 只匹配人能看到的文字，避免命中图片地址等 JSON 字段。旧版引用消息的正文可能不是 JSON。 */
    String READABLE_TEXT = """
            CASE WHEN m.msg_type = 1 THEN m.content
                 WHEN NOT JSON_VALID(m.content) THEN IF(m.msg_type = 5, m.content, NULL)
                 WHEN m.msg_type = 5 THEN JSON_UNQUOTE(JSON_EXTRACT(m.content, '$.text'))
                 WHEN m.msg_type = 9 THEN JSON_UNQUOTE(JSON_EXTRACT(m.content, '$.name'))
                 WHEN m.msg_type IN (2, 6) THEN JSON_UNQUOTE(JSON_EXTRACT(m.content, '$.caption'))
                 WHEN m.msg_type IN (10, 11) THEN JSON_UNQUOTE(JSON_EXTRACT(m.content, '$.title')) END
            """;

    /** #{sameTimeId} 为同一时刻里本来源尚未返回的最大 id（不含）。 */
    String BEFORE_CURSOR = """
               <if test="sendTime != null">
                 AND (m.send_time &lt; #{sendTime} OR (m.send_time = #{sendTime} AND m.id &lt; #{sameTimeId}))
               </if>
            """;

    String MATCHES = """
               AND hit.matched_text COLLATE utf8mb4_general_ci LIKE CONCAT('%', #{keyword}, '%') ESCAPE '!'
             ORDER BY hit.send_time DESC, hit.msg_id DESC
             LIMIT #{limit}
            </script>
            """;

    @Select("""
            <script>
            SELECT hit.*,
                   COALESCE(NULLIF(r.remark, ''), NULLIF(u.nick_name, ''), u.user_name) AS conversation_name,
                   u.avatar AS conversation_avatar,
                   IF(hit.sender_id = #{userId}, me.nick_name,
                      COALESCE(NULLIF(r.remark, ''), NULLIF(u.nick_name, ''), u.user_name)) AS sender_name
              FROM (
                SELECT m.id AS msg_id, m.conversation_id, m.sender_id, m.msg_type, m.content, m.send_time,
                       IF(c.user_a_id = #{userId}, c.user_b_id, c.user_a_id) AS peer_id,
            """ + READABLE_TEXT + """
                       AS matched_text
                  FROM im_conversation c
                  JOIN im_message m ON m.conversation_id = c.id
                 WHERE (c.user_a_id = #{userId} OR c.user_b_id = #{userId})
                   AND c.status = '0' AND c.del_flag = '0'
                   AND m.del_flag = '0' AND m.msg_type IN (1, 2, 5, 6, 9)
                   AND (m.sender_id != #{userId} OR m.sender_hidden = 0)
                   AND (m.receiver_id != #{userId} OR m.receiver_hidden = 0)
            """ + BEFORE_CURSOR + """
              ) hit
              JOIN sys_user u ON u.user_id = hit.peer_id AND u.status = '0' AND u.del_flag = '0'
              JOIN sys_user me ON me.user_id = #{userId}
              LEFT JOIN im_friend_remark r ON r.owner_user_id = #{userId} AND r.friend_user_id = hit.peer_id
             WHERE hit.matched_text IS NOT NULL
            """ + MATCHES)
    List<ImSearchHitVO> searchDirect(@Param("userId") Long userId, @Param("keyword") String keyword,
                                     @Param("sendTime") LocalDateTime sendTime, @Param("sameTimeId") Long sameTimeId,
                                     @Param("limit") int limit);

    @Select("""
            <script>
            SELECT hit.*, g.group_name AS conversation_name, g.group_avatar AS conversation_avatar,
                   COALESCE(NULLIF(r.remark, ''), NULLIF(sm.group_nickname, ''), NULLIF(su.nick_name, ''),
                            NULLIF(ss.display_name, ''), ss.federation_id) AS sender_name
              FROM (
                SELECT m.id AS msg_id, m.group_id, m.sender_id, m.msg_type, m.content, m.send_time,
            """ + READABLE_TEXT + """
                       AS matched_text
                  FROM im_group_member mb
                  JOIN im_group_message m ON m.group_id = mb.group_id AND m.id > mb.join_message_id
                 WHERE mb.user_id = #{userId} AND mb.status = '0'
                   AND m.del_flag = '0' AND m.msg_type IN (1, 2, 5, 6, 9, 10, 11)
                   AND (m.sender_id != #{userId} OR m.sender_hidden = 0)
                   AND (m.sender_id = #{userId} OR NOT EXISTS (SELECT 1 FROM im_federation_message fm
                                                WHERE fm.message_id = m.id AND fm.federation_id IS NULL))
                   AND NOT EXISTS (SELECT 1 FROM im_group_message_hidden h
                                    WHERE h.message_id = m.id AND h.user_id = #{userId})
            """ + BEFORE_CURSOR + """
              ) hit
              JOIN im_group g ON g.id = hit.group_id AND g.status = '0' AND g.del_flag = '0'
              LEFT JOIN im_group_member sm ON sm.group_id = hit.group_id AND sm.user_id = hit.sender_id
              LEFT JOIN sys_user su ON su.user_id = hit.sender_id
              LEFT JOIN im_federation_shadow_user ss ON ss.user_id = hit.sender_id
              LEFT JOIN im_friend_remark r ON r.owner_user_id = #{userId} AND r.friend_user_id = hit.sender_id
             WHERE hit.matched_text IS NOT NULL
            """ + MATCHES)
    List<ImSearchHitVO> searchGroups(@Param("userId") Long userId, @Param("keyword") String keyword,
                                     @Param("sendTime") LocalDateTime sendTime, @Param("sameTimeId") Long sameTimeId,
                                     @Param("limit") int limit);
}
