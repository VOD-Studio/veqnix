package com.lxq.cloud.module.im.group.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lxq.cloud.module.im.group.entity.ImGroupMember;
import com.lxq.cloud.module.im.group.vo.ImGroupMemberVO;
import com.lxq.cloud.module.im.group.vo.ImGroupReaderVO;
import com.lxq.cloud.module.im.group.vo.ImMentionVO;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

/**
 * IM 群成员 Mapper。
 *
 * @author lxq
 */
public interface ImGroupMemberMapper extends BaseMapper<ImGroupMember>
{
    /**
     * 邀请入群（幂等）：唯一键 (group_id,user_id)；命中已退出行则复活——
     * 角色重置为普通成员、入群/已读水位重置为当前群最后消息、未读清零、入群时间刷新。
     * 注意：调用方必须先查后插，在群成员（status='0'）直接短路跳过，
     * 否则本语句会把在群管理员的角色与水位误重置。
     */
    @Options(useGeneratedKeys = true, keyProperty = "id")
    @Insert("""
            INSERT INTO im_group_member
                (group_id, user_id, role, join_message_id, last_read_message_id, unread_count,
                 join_time, status, create_time, update_time)
            VALUES
                (#{groupId}, #{userId}, #{role}, #{joinMessageId}, #{lastReadMessageId}, #{unreadCount},
                 #{joinTime}, #{status}, #{createTime}, #{updateTime})
            ON DUPLICATE KEY UPDATE
                role = VALUES(role),
                join_message_id = VALUES(join_message_id),
                last_read_message_id = VALUES(last_read_message_id),
                unread_count = 0,
                conversation_hidden = 0,
                pinned_at = NULL,
                notify_muted = 0,
                announcement_read_at = NULL,
                muted = 0,
                federation_muted_until = NULL,
                mute_reason = NULL,
                join_time = VALUES(join_time),
                status = '0',
                update_time = CURRENT_TIMESTAMP(3)
            """)
    int insertOrRejoin(ImGroupMember member);

    @Select("""
            SELECT *
              FROM im_group_member
             WHERE group_id = #{groupId}
               AND user_id = #{userId}
             LIMIT 1
            """)
    ImGroupMember selectMember(@Param("groupId") Long groupId, @Param("userId") Long userId);

    @Update("""
            UPDATE im_group_member
               SET announcement_read_at = #{readAt}
             WHERE group_id = #{groupId}
               AND user_id = #{userId}
               AND status = '0'
               AND (announcement_read_at IS NULL OR announcement_read_at < #{readAt})
            """)
    int markAnnouncementRead(@Param("groupId") Long groupId, @Param("userId") Long userId,
                             @Param("readAt") LocalDateTime readAt);

    @Update("""
            UPDATE im_group_member
               SET conversation_hidden = #{hidden}
             WHERE group_id = #{groupId}
               AND user_id = #{userId}
               AND status = '0'
               AND conversation_hidden <> #{hidden}
            """)
    int setConversationHidden(@Param("groupId") Long groupId, @Param("userId") Long userId,
                              @Param("hidden") boolean hidden);

    @Update("""
            UPDATE im_group_member
               SET pinned_at = IF(#{pinned}, CURRENT_TIMESTAMP(3), NULL)
             WHERE group_id = #{groupId}
               AND user_id = #{userId}
               AND status = '0'
               AND (pinned_at IS NULL) = #{pinned}
            """)
    int setConversationPinned(@Param("groupId") Long groupId, @Param("userId") Long userId,
                              @Param("pinned") boolean pinned);

    /** 本人的免打扰偏好，与管理员设置的禁言 muted 无关。 */
    @Update("""
            UPDATE im_group_member
               SET notify_muted = #{muted}
             WHERE group_id = #{groupId}
               AND user_id = #{userId}
               AND status = '0'
               AND notify_muted <> #{muted}
            """)
    int setNotifyMuted(@Param("groupId") Long groupId, @Param("userId") Long userId, @Param("muted") boolean muted);

    @Update("""
            UPDATE im_group_member
               SET announcement_hidden = COALESCE(#{announcementHidden}, announcement_hidden),
                   pins_hidden = COALESCE(#{pinsHidden}, pins_hidden)
             WHERE group_id = #{groupId} AND user_id = #{userId} AND status = '0'
            """)
    int updateHeaderVisibility(@Param("groupId") Long groupId, @Param("userId") Long userId,
                               @Param("announcementHidden") Boolean announcementHidden, @Param("pinsHidden") Boolean pinsHidden);

    /** 在群成员用户ID列表（推送目标快照用）。 */
    @Select("""
            SELECT user_id
              FROM im_group_member
             WHERE group_id = #{groupId}
               AND status = '0'
            """)
    List<Long> selectActiveMemberIds(@Param("groupId") Long groupId);

    /** 批量计算本人消息的已读人数时，一个群只查询一次成员水位。 */
    @Select("""
            SELECT user_id, join_message_id, last_read_message_id
              FROM im_group_member
             WHERE group_id = #{groupId}
               AND status = '0'
               AND user_id <> #{senderId}
            """)
    List<ImGroupMember> selectRecipientWatermarks(@Param("groupId") Long groupId, @Param("senderId") Long senderId);

    @Select("""
            SELECT m.user_id,
                   COALESCE(NULLIF(r.remark, ''), NULLIF(m.group_nickname, ''), s.display_name, NULLIF(u.nick_name, ''), u.user_name) AS display_name,
                   COALESCE(NULLIF(s.avatar_url, ''), u.avatar) AS avatar
              FROM im_group_member m
              LEFT JOIN sys_user u ON u.user_id = m.user_id
              LEFT JOIN im_federation_shadow_user s ON s.user_id = m.user_id
              LEFT JOIN im_federation_read_receipt f ON f.group_id=m.group_id AND f.user_id=m.user_id
              LEFT JOIN im_federation_message msg ON msg.group_id=m.group_id AND msg.message_id=#{messageId}
              LEFT JOIN im_friend_remark r
                ON r.owner_user_id = #{senderId}
               AND r.friend_user_id = m.user_id
             WHERE m.group_id = #{groupId}
               AND m.status = '0'
               AND m.user_id <> #{senderId}
               AND m.join_message_id < #{messageId}
               AND ((s.user_id IS NULL AND m.last_read_message_id >= #{messageId})
                    OR (s.user_id IS NOT NULL AND f.last_read_seq >= msg.seq))
             ORDER BY m.join_time, m.id
            """)
    List<ImGroupReaderVO> selectReaders(@Param("groupId") Long groupId, @Param("senderId") Long senderId,
                                       @Param("messageId") Long messageId);

    /**
     * 群成员名录（含已退出成员）：JOIN sys_user 取昵称/头像/账号，在群者排前、按角色与入群时间排序。
     * 历史消息昵称映射与群管理抽屉共用一个接口——退出成员的历史消息仍需显示昵称。
     */
    @Select("""
            SELECT m.user_id,
                   u.user_name,
                   u.nick_name,
                   (NULLIF(r.remark, '') IS NOT NULL) AS custom_remark,
                   COALESCE(NULLIF(r.remark, ''), NULLIF(u.nick_name, ''), u.user_name) AS remark,
                   u.avatar,
                   m.group_nickname,
                   m.role,
                   m.status,
                   (m.muted AND (m.federation_muted_until IS NULL OR m.federation_muted_until > CURRENT_TIMESTAMP(3))) AS muted,
                   CASE
                       WHEN m.muted AND (m.federation_muted_until IS NULL OR m.federation_muted_until > CURRENT_TIMESTAMP(3))
                       THEN m.federation_muted_until
                       ELSE NULL
                   END AS muted_until,
                   CASE
                       WHEN m.muted AND (m.federation_muted_until IS NULL OR m.federation_muted_until > CURRENT_TIMESTAMP(3))
                       THEN NULLIF(m.mute_reason, '')
                       ELSE NULL
                   END AS mute_reason,
                   m.join_time
              FROM im_group_member m
              LEFT JOIN `sys_user` u ON u.user_id = m.user_id
              LEFT JOIN im_friend_remark r
                ON r.owner_user_id = #{viewerUserId}
               AND r.friend_user_id = m.user_id
             WHERE m.group_id = #{groupId}
             ORDER BY m.status ASC, m.role ASC, m.join_time ASC, m.id ASC
            """)
    List<ImGroupMemberVO> selectMemberList(@Param("groupId") Long groupId,
                                           @Param("viewerUserId") Long viewerUserId);

    /** 更新本人的群昵称与头像挂件（仅限在群成员，幂等重写）。 */
    @Update("""
            UPDATE im_group_member
               SET group_nickname = #{groupNickname},
                   update_time = CURRENT_TIMESTAMP(3)
             WHERE group_id = #{groupId}
               AND user_id = #{userId}
               AND status = '0'
            """)
    int updateGroupNickname(@Param("groupId") Long groupId, @Param("userId") Long userId,
                            @Param("groupNickname") String groupNickname);

    /** 禁言/解除禁言（幂等：状态相同时更新 0 行，service 层先查后改）。 */
    default int updateMuted(Long groupId, Long userId, boolean muted)
    {
        return updateMuteDetails(groupId, userId, muted, null, null);
    }

    @Update("""
            UPDATE im_group_member
               SET muted = #{muted},
                   federation_muted_until = #{until},
                   mute_reason = #{reason},
                   update_time = CURRENT_TIMESTAMP(3)
             WHERE group_id = #{groupId}
               AND user_id = #{userId}
               AND status = '0'
            """)
    int updateMuteDetails(@Param("groupId") Long groupId, @Param("userId") Long userId,
                    @Param("muted") boolean muted, @Param("until") LocalDateTime until, @Param("reason") String reason);

    /** 发群消息后全员未读 +1（排除发送者，一条 UPDATE 完成）。 */
    @Update("""
            UPDATE im_group_member
               SET unread_count = unread_count + 1,
                   conversation_hidden = 0,
                   update_time = CURRENT_TIMESTAMP(3)
             WHERE group_id = #{groupId}
               AND status = '0'
               AND user_id <> #{senderId}
            """)
    int incrementUnreadExceptSender(@Param("groupId") Long groupId, @Param("senderId") Long senderId);

    /** 删除一条未读消息后，仅调整本人的未读数和仍可见的 @我 提示。 */
    @Update("""
            UPDATE im_group_member m
               SET unread_count = GREATEST(0, CAST(m.unread_count AS SIGNED) - 1),
                   mention_unread = m.mention_unread AND #{hasVisibleMention}
             WHERE m.group_id = #{groupId}
               AND m.user_id = #{userId}
               AND m.status = '0'
               AND m.last_read_message_id < #{messageId}
            """)
    int decrementUnreadForHiddenMessage(@Param("groupId") Long groupId, @Param("userId") Long userId,
                                       @Param("messageId") Long messageId,
                                       @Param("hasVisibleMention") boolean hasVisibleMention);

    /**
     * 发消息时按 ID 批量取在群成员的提及快照，支持站内与跨站身份，优先使用群昵称。
     * 不在群的 id 查不到行，调用方据此静默剔除（挑选后被踢场景）。
     */
    @Select("""
            <script>
            SELECT m.user_id,
                   COALESCE(NULLIF(m.group_nickname, ''),
                            CASE WHEN s.display_name = s.federation_id OR s.display_name REGEXP '^(https?://|[0-9a-fA-F-]{36}$)'
                                 THEN NULL ELSE NULLIF(s.display_name, '') END,
                            NULLIF(u.nick_name, ''), u.user_name, '跨站成员') AS nick_name
              FROM im_group_member m
              LEFT JOIN `sys_user` u ON u.user_id = m.user_id
              LEFT JOIN im_federation_shadow_user s ON s.user_id = m.user_id
             WHERE m.group_id = #{groupId}
               AND m.status = '0'
               AND (u.user_id IS NOT NULL OR s.user_id IS NOT NULL)
               AND m.user_id IN
               <foreach collection="userIds" item="userId" open="(" separator="," close=")">
                 #{userId}
               </foreach>
            </script>
            """)
    List<ImMentionVO> selectActiveMentionViews(@Param("groupId") Long groupId,
                                               @Param("userIds") List<Long> userIds);

    /** 被 @ 成员的"有人@我"标记置 1（排除发送者，仅限在群成员）。 */
    @Update("""
            <script>
            UPDATE im_group_member
               SET mention_unread = 1,
                   update_time = CURRENT_TIMESTAMP(3)
             WHERE group_id = #{groupId}
               AND status = '0'
               AND user_id != #{senderId}
               AND user_id IN
               <foreach collection="userIds" item="userId" open="(" separator="," close=")">
                 #{userId}
               </foreach>
            </script>
            """)
    int markMentionUnread(@Param("groupId") Long groupId, @Param("userIds") List<Long> userIds,
                          @Param("senderId") Long senderId);

    /** @所有人：全员"有人@我"标记置 1（排除发送者，仅限在群成员）。 */
    @Update("""
            UPDATE im_group_member
               SET mention_unread = 1,
                   update_time = CURRENT_TIMESTAMP(3)
             WHERE group_id = #{groupId}
               AND status = '0'
               AND user_id <> #{senderId}
            """)
    int markMentionUnreadAll(@Param("groupId") Long groupId, @Param("senderId") Long senderId);

    /** 群已读：清未读（含"有人@我"标记）并把已读水位顶到群最后消息（GREATEST 防并发回退）。 */
    @Update("""
            UPDATE im_group_member
               SET unread_count = 0,
                   mention_unread = 0,
                   last_read_message_id = GREATEST(last_read_message_id, #{lastMessageId}),
                   update_time = CURRENT_TIMESTAMP(3)
             WHERE group_id = #{groupId}
               AND user_id = #{userId}
               AND status = '0'
            """)
    int markRead(@Param("groupId") Long groupId, @Param("userId") Long userId,
                 @Param("lastMessageId") Long lastMessageId);

    /** 发送者自发消息视为已读：已读水位顶到本条消息。 */
    @Update("""
            UPDATE im_group_member
               SET last_read_message_id = GREATEST(last_read_message_id, #{messageId}),
                   conversation_hidden = 0,
                   update_time = CURRENT_TIMESTAMP(3)
             WHERE group_id = #{groupId}
               AND user_id = #{senderId}
               AND status = '0'
            """)
    int updateSenderRead(@Param("groupId") Long groupId, @Param("senderId") Long senderId,
                         @Param("messageId") Long messageId);

    /** 退出/被移出：软删成员行（留痕供审计与历史消息昵称映射）。 */
    @Update("""
            UPDATE im_group_member
               SET status = '1',
                   update_time = CURRENT_TIMESTAMP(3)
             WHERE group_id = #{groupId}
               AND user_id = #{userId}
               AND status = '0'
            """)
    int exitMember(@Param("groupId") Long groupId, @Param("userId") Long userId);

    @Select("""
            SELECT COUNT(*)
              FROM im_group_member
             WHERE group_id = #{groupId}
               AND status = '0'
            """)
    int countActiveMembers(@Param("groupId") Long groupId);

    /** 群主退群的转让候选：在群、非本人，管理员（role=2）优先、其次最早入群成员。 */
    @Select("""
            SELECT *
              FROM im_group_member
             WHERE group_id = #{groupId}
               AND status = '0'
               AND user_id <> #{excludeUserId}
             ORDER BY role ASC, join_time ASC, id ASC
             LIMIT 1
            """)
    ImGroupMember selectOwnerTransferCandidate(@Param("groupId") Long groupId,
                                               @Param("excludeUserId") Long excludeUserId);
}
