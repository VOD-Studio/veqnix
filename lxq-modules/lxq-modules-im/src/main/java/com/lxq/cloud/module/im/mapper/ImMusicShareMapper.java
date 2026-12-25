package com.lxq.cloud.module.im.mapper;

import com.lxq.cloud.module.im.vo.ImMusicShareVO;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 从聊天记录中找出歌曲分享。可见范围与各会话的历史记录一致：
 * 不含本人删除的消息、入群前的消息、撤回的消息和仍在等待跨站确认的他人消息。
 */
public interface ImMusicShareMapper
{
    @Select("""
            SELECT m.id AS msg_id, m.conversation_id, m.sender_id AS sharer_id, m.content, m.send_time,
                   COALESCE(NULLIF(r.remark, ''), NULLIF(u.nick_name, ''), u.user_name) AS sharer_name
              FROM im_conversation c
              JOIN im_message m ON m.conversation_id = c.id
              JOIN sys_user u ON u.user_id = m.sender_id
              LEFT JOIN im_friend_remark r ON r.owner_user_id = #{userId} AND r.friend_user_id = m.sender_id
             WHERE (c.user_a_id = #{userId} OR c.user_b_id = #{userId})
               AND c.status = '0' AND c.del_flag = '0'
               AND m.del_flag = '0' AND m.msg_type = 1 AND m.send_time >= #{since}
               AND m.content LIKE '分享歌曲：%'
               AND (m.sender_id != #{userId} OR m.sender_hidden = 0)
               AND (m.receiver_id != #{userId} OR m.receiver_hidden = 0)
             ORDER BY m.send_time DESC, m.id DESC
             LIMIT #{limit}
            """)
    List<ImMusicShareVO> selectDirect(@Param("userId") Long userId, @Param("since") LocalDateTime since,
                                      @Param("limit") int limit);

    @Select("""
            SELECT m.id AS msg_id, m.group_id, m.sender_id AS sharer_id, m.content, m.send_time,
                   COALESCE(NULLIF(r.remark, ''), NULLIF(sm.group_nickname, ''), NULLIF(su.nick_name, ''),
                            NULLIF(ss.display_name, ''), ss.federation_id) AS sharer_name
              FROM im_group_member mb
              JOIN im_group g ON g.id = mb.group_id AND g.status = '0' AND g.del_flag = '0'
              JOIN im_group_message m ON m.group_id = mb.group_id AND m.id > mb.join_message_id
              LEFT JOIN im_group_member sm ON sm.group_id = m.group_id AND sm.user_id = m.sender_id
              LEFT JOIN sys_user su ON su.user_id = m.sender_id
              LEFT JOIN im_federation_shadow_user ss ON ss.user_id = m.sender_id
              LEFT JOIN im_friend_remark r ON r.owner_user_id = #{userId} AND r.friend_user_id = m.sender_id
             WHERE mb.user_id = #{userId} AND mb.status = '0'
               AND m.del_flag = '0' AND m.msg_type = 1 AND m.send_time >= #{since}
               AND m.content LIKE '分享歌曲：%'
               AND (m.sender_id != #{userId} OR m.sender_hidden = 0)
               AND (m.sender_id = #{userId} OR NOT EXISTS (SELECT 1 FROM im_federation_message fm
                                            WHERE fm.message_id = m.id AND fm.federation_id IS NULL))
               AND NOT EXISTS (SELECT 1 FROM im_group_message_hidden h
                                WHERE h.message_id = m.id AND h.user_id = #{userId})
             ORDER BY m.send_time DESC, m.id DESC
             LIMIT #{limit}
            """)
    List<ImMusicShareVO> selectGroups(@Param("userId") Long userId, @Param("since") LocalDateTime since,
                                      @Param("limit") int limit);
}
