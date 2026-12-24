package com.lxq.cloud.module.im.group.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lxq.cloud.module.im.group.entity.ImGroupMessage;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/**
 * IM 群聊消息 Mapper。
 *
 * @author lxq
 */
public interface ImGroupMessageMapper extends BaseMapper<ImGroupMessage>
{
    /** 只有当前全体成员入群后可见的联邦对话才可作为跨站回复的上下文。 */
    @Select("SELECT COALESCE(MAX(join_message_id),0) FROM im_group_member WHERE group_id=#{groupId} AND status='0'")
    long sharedHistoryFloor(@Param("groupId") long groupId);

    @Select("""
            SELECT EXISTS(SELECT 1 FROM im_federation_message
                           WHERE group_id=#{groupId} AND message_id=#{messageId}
                             AND seq IS NOT NULL AND federation_id IS NOT NULL)
            """)
    boolean isConfirmedShared(@Param("groupId") long groupId, @Param("messageId") long messageId);

    /** 公告必须是已确认的当前版本，不能将开启联邦前的公告带给新成员。 */
    @Select("""
            SELECT g.announcement FROM im_group g
              JOIN im_federation_message f ON f.group_id=g.id AND f.event_type='x.info.lxq.announcement'
              JOIN im_group_message m ON m.id=f.message_id AND m.group_id=g.id
             WHERE g.id=#{groupId} AND f.seq IS NOT NULL AND m.id>#{floor} AND m.del_flag='0'
               AND m.msg_type=12 AND m.send_time=g.announcement_updated_at
               AND BINARY JSON_UNQUOTE(JSON_EXTRACT(f.payload,'$.content'))=BINARY g.announcement
             LIMIT 1
            """)
    String sharedAnnouncement(@Param("groupId") long groupId, @Param("floor") long floor);

    /** 按接收者过滤群消息正文；该条件也适用于置顶列表，撤回由调用方处理。 */
    String VISIBLE_TO_USER = """
               AND m.id > #{joinMessageId}
               AND m.del_flag = '0'
               AND (m.sender_id <> #{userId} OR m.sender_hidden = 0)
               AND (m.sender_id = #{userId} OR NOT EXISTS (SELECT 1 FROM im_federation_message fm
                                          WHERE fm.message_id = m.id AND fm.federation_id IS NULL))
               AND NOT EXISTS (SELECT 1 FROM im_group_message_hidden h
                                WHERE h.message_id = m.id AND h.user_id = #{userId})
            """;

    @Select("""
            SELECT m.*
              FROM im_group_message m
             WHERE m.group_id = #{groupId}
               AND m.id = #{messageId}
            """ + VISIBLE_TO_USER)
    ImGroupMessage selectVisibleMessage(@Param("groupId") Long groupId, @Param("messageId") Long messageId,
                                       @Param("userId") Long userId, @Param("joinMessageId") long joinMessageId);

    /** 在群且可见该消息的用户，供需要发送消息内容的群事件快照使用。 */
    @Select("""
            SELECT mb.user_id
              FROM im_group_message m
              JOIN im_group g ON g.id = m.group_id AND g.status = '0' AND g.del_flag = '0'
              JOIN im_group_member mb ON mb.group_id = m.group_id AND mb.status = '0'
             WHERE m.group_id = #{groupId}
               AND m.id = #{messageId}
               AND m.del_flag = '0'
               AND m.id > mb.join_message_id
               AND (m.sender_id <> mb.user_id OR m.sender_hidden = 0)
               AND (m.sender_id = mb.user_id OR NOT EXISTS (SELECT 1 FROM im_federation_message fm
                                             WHERE fm.message_id = m.id AND fm.federation_id IS NULL))
               AND NOT EXISTS (SELECT 1 FROM im_group_message_hidden h
                                WHERE h.message_id = m.id AND h.user_id = mb.user_id)
            """)
    List<Long> selectVisibleMemberIds(@Param("groupId") Long groupId, @Param("messageId") Long messageId);

    @Select("""
            SELECT EXISTS (SELECT 1 FROM im_federation_message
                            WHERE message_id = #{messageId} AND federation_id IS NULL)
            """)
    boolean isPendingFederated(@Param("messageId") Long messageId);

    @Update("""
            UPDATE im_group_message
               SET sender_hidden = 1
             WHERE id = #{messageId}
               AND group_id = #{groupId}
               AND sender_id = #{senderId}
               AND sender_hidden = 0
               AND del_flag = '0'
            """)
    int hideFromSender(@Param("groupId") Long groupId, @Param("messageId") Long messageId,
                       @Param("senderId") Long senderId);

    @Insert("""
            INSERT IGNORE INTO im_group_message_hidden (message_id, user_id)
            VALUES (#{messageId}, #{userId})
            """)
    int hideFromMember(@Param("messageId") Long messageId, @Param("userId") Long userId);

    @Select("""
            SELECT EXISTS (SELECT 1 FROM im_group_message_hidden
                            WHERE message_id = #{messageId} AND user_id = #{userId})
            """)
    boolean isHiddenFromMember(@Param("messageId") Long messageId, @Param("userId") Long userId);

    @Select("""
            SELECT EXISTS (
              SELECT 1 FROM im_group_message msg
               WHERE msg.group_id = #{groupId}
                 AND msg.id > #{readThrough}
                 AND msg.sender_id <> #{userId}
                 AND msg.del_flag = '0'
                 AND NOT EXISTS (SELECT 1 FROM im_group_message_hidden h
                                  WHERE h.message_id = msg.id AND h.user_id = #{userId})
                 AND (JSON_CONTAINS(IF(JSON_VALID(msg.mention_json), msg.mention_json, '[]'),
                                    JSON_OBJECT('userId', CAST(#{userId} AS SIGNED)))
                      OR JSON_CONTAINS(IF(JSON_VALID(msg.mention_json), msg.mention_json, '[]'),
                                       JSON_OBJECT('userId', -1)))
            )
            """)
    boolean hasVisibleUnreadMention(@Param("groupId") Long groupId, @Param("userId") Long userId,
                                    @Param("readThrough") long readThrough);

    String UNREAD_MENTIONS = """
              FROM im_group_message msg
              JOIN im_group_member m ON m.group_id = msg.group_id AND m.user_id = #{userId} AND m.status = '0'
             WHERE msg.group_id = #{groupId}
               AND msg.id > GREATEST(m.join_message_id, m.last_read_message_id)
               AND msg.sender_id <> #{userId}
               AND msg.del_flag = '0'
               AND msg.msg_type <> 4
               AND NOT EXISTS (SELECT 1 FROM im_group_message_hidden h
                                WHERE h.message_id = msg.id AND h.user_id = #{userId})
               AND (JSON_CONTAINS(IF(JSON_VALID(msg.mention_json), msg.mention_json, '[]'),
                                  JSON_OBJECT('userId', CAST(#{userId} AS SIGNED)))
                    OR JSON_CONTAINS(IF(JSON_VALID(msg.mention_json), msg.mention_json, '[]'),
                                     JSON_OBJECT('userId', -1)))
            """;

    /** 开启免打扰的群只提醒 @我 的消息，用该数代替群未读，其他消息不再触发通知。 */
    @Select("SELECT COUNT(*) " + UNREAD_MENTIONS)
    int countUnreadMentions(@Param("groupId") Long groupId, @Param("userId") Long userId);

    /** 未开启免打扰或没有未读 @我 时返回 null。 */
    @Select("SELECT MAX(msg.id) " + UNREAD_MENTIONS + " AND m.notify_muted = 1")
    Long selectMutedGroupMention(@Param("groupId") Long groupId, @Param("userId") Long userId);

    /** 撤回：只改撤回涉及的列且仅对未撤回消息生效（整实体 updateById 会把并发改过的列写回旧值） */
    @Update("""
            UPDATE im_group_message
               SET msg_type = 4,
                   content = '',
                   mention_json = '',
                   update_time = CURRENT_TIMESTAMP(3)
             WHERE id = #{messageId}
               AND msg_type <> 4
               AND sender_hidden = 0
               AND del_flag = '0'
            """)
    int revokeMessage(@Param("messageId") Long messageId);

    /**
     * 幂等写入群消息。唯一键 (sender_id, client_msg_id) 冲突返回 0，
     * 调用方读取原消息且不得重复增加未读数（与单聊同型）。
     */
    @Options(useGeneratedKeys = true, keyProperty = "id")
    @Insert("""
            INSERT IGNORE INTO im_group_message
                (client_msg_id, group_id, sender_id, content,
                 msg_type, mention_json, del_flag, send_time, update_time)
            VALUES
                (#{clientMsgId}, #{groupId}, #{senderId}, #{content},
                 #{msgType}, #{mentionJson}, #{delFlag}, #{sendTime}, #{updateTime})
            """)
    int insertIdempotently(ImGroupMessage message);

    @Select("""
            SELECT *
              FROM im_group_message
             WHERE sender_id = #{senderId}
               AND client_msg_id = #{clientMsgId}
             LIMIT 1
            """)
    ImGroupMessage selectByClientMessage(@Param("senderId") Long senderId,
                                         @Param("clientMsgId") String clientMsgId);

    /** 读到新消息后，只通知本次水位推进涉及的在群消息作者。 */
    @Select("""
            SELECT DISTINCT msg.sender_id
              FROM im_group_message msg
              JOIN im_group_member m ON m.group_id = msg.group_id AND m.user_id = msg.sender_id
                   AND m.status = '0' AND m.join_message_id < msg.id
             WHERE msg.group_id = #{groupId}
               AND msg.id > #{previousMessageId}
               AND msg.id <= #{lastMessageId}
               AND msg.sender_id <> #{readerId}
               AND msg.del_flag = '0'
               AND msg.msg_type NOT IN (4, 8)
            """)
    List<Long> selectReceiptAuthorIds(@Param("groupId") Long groupId, @Param("readerId") Long readerId,
                                      @Param("previousMessageId") long previousMessageId,
                                      @Param("lastMessageId") long lastMessageId);
}
