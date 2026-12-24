package com.lxq.cloud.module.im.mapper;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lxq.cloud.module.im.vo.ImMonitorConversationVO;
import com.lxq.cloud.module.im.vo.ImMonitorGroupVO;
import com.lxq.cloud.module.im.vo.ImMonitorMessageVO;
import com.lxq.cloud.module.im.vo.ImMonitorUserVO;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;

/**
 * 管理端聊天审计只读 Mapper（不绑定当前用户，调用方必须已过权限校验）。
 *
 * @author lxq
 */
public interface ImMonitorMapper
{
    /**
     * 用户审计卡片分页：平台用户 + IM 活跃统计（相关子查询），最近活跃者靠前。
     */
    @Select("""
            <script>
            SELECT u.user_id,
                   u.user_name,
                   u.nick_name,
                   u.avatar,
                   (SELECT COUNT(*) FROM im_conversation c
                     WHERE c.del_flag = '0'
                       AND (c.user_a_id = u.user_id OR c.user_b_id = u.user_id)) AS conversation_count,
                   (SELECT COUNT(*) FROM im_message m
                     WHERE m.del_flag = '0' AND m.sender_id = u.user_id) AS message_count,
                   (SELECT MAX(m.send_time) FROM im_message m
                     WHERE m.del_flag = '0'
                       AND (m.sender_id = u.user_id OR m.receiver_id = u.user_id)) AS last_active_time
              FROM `sys_user` u
             WHERE u.del_flag = '0'
               <if test="keyword != null and keyword != ''">
                 AND (u.user_name LIKE CONCAT('%', #{keyword}, '%')
                      OR u.nick_name LIKE CONCAT('%', #{keyword}, '%'))
               </if>
             ORDER BY last_active_time IS NULL, last_active_time DESC, u.user_id ASC
            </script>
            """)
    Page<ImMonitorUserVO> selectUserPage(Page<ImMonitorUserVO> page,
                                         @Param("keyword") String keyword);

    /**
     * 全量会话分页：LEFT JOIN 平台用户取双方昵称/头像（已注销用户也会保留会话行），
     * 关联最后一条消息生成预览，子查询统计会话消息数；userId 可选过滤该用户参与的会话。
     */
    @Select("""
            <script>
            SELECT c.id AS conversation_id,
                   c.user_a_id,
                   ua.user_name AS user_a_user_name,
                   ua.nick_name AS user_a_nick_name,
                   ua.avatar AS user_a_avatar,
                   c.user_b_id,
                   ub.user_name AS user_b_user_name,
                   ub.nick_name AS user_b_nick_name,
                   ub.avatar AS user_b_avatar,
                   c.last_message_id,
                   m.content AS last_message_content,
                   m.msg_type AS last_message_type,
                   c.last_message_time,
                   c.create_time,
                   (SELECT COUNT(*) FROM im_message x
                     WHERE x.conversation_id = c.id AND x.del_flag = '0') AS message_count
              FROM im_conversation c
              LEFT JOIN `sys_user` ua ON ua.user_id = c.user_a_id
              LEFT JOIN `sys_user` ub ON ub.user_id = c.user_b_id
              LEFT JOIN im_message m ON m.id = c.last_message_id
             WHERE c.del_flag = '0'
               <if test="userId != null">
                 AND (c.user_a_id = #{userId} OR c.user_b_id = #{userId})
               </if>
               <if test="keyword != null and keyword != ''">
                 AND (ua.nick_name LIKE CONCAT('%', #{keyword}, '%')
                      OR ua.user_name LIKE CONCAT('%', #{keyword}, '%')
                      OR ub.nick_name LIKE CONCAT('%', #{keyword}, '%')
                      OR ub.user_name LIKE CONCAT('%', #{keyword}, '%'))
               </if>
               <if test="beginTime != null">
                 AND COALESCE(c.last_message_time, c.create_time) &gt;= #{beginTime}
               </if>
               <if test="endTime != null">
                 AND COALESCE(c.last_message_time, c.create_time) &lt;= #{endTime}
               </if>
             ORDER BY COALESCE(c.last_message_time, c.create_time) DESC, c.id DESC
            </script>
            """)
    Page<ImMonitorConversationVO> selectConversationPage(Page<ImMonitorConversationVO> page,
                                                         @Param("userId") Long userId,
                                                         @Param("keyword") String keyword,
                                                         @Param("beginTime") LocalDateTime beginTime,
                                                         @Param("endTime") LocalDateTime endTime);

    /**
     * 会话消息分页（DESC：第 1 页即最新一页，前端反转后按时间正序渲染）。
     */
    @Select("""
            SELECT m.id AS msg_id,
                   m.conversation_id,
                   m.sender_id,
                   u.nick_name AS sender_nick_name,
                   u.avatar AS sender_avatar,
                   m.receiver_id,
                   m.content,
                   m.msg_type,
                   m.msg_status,
                   m.send_time
              FROM im_message m
              LEFT JOIN `sys_user` u ON u.user_id = m.sender_id
             WHERE m.conversation_id = #{conversationId}
               AND m.del_flag = '0'
             ORDER BY m.send_time DESC, m.id DESC
            """)
    Page<ImMonitorMessageVO> selectMessagePage(Page<ImMonitorMessageVO> page,
                                               @Param("conversationId") Long conversationId);

    /**
     * 群聊审计分页：群 + 群主昵称 + 成员数/消息数统计，关联最后一条消息出预览；
     * 附成员头像 GROUP_CONCAT（群主优先限 9）作默认九宫格头像数据源。
     * 已解散群照常展示（合规留痕）；keyword 匹配群名/群主昵称/群主账号。
     */
    @Select("""
            <script>
            SELECT g.id AS group_id,
                   g.group_name,
                   g.group_avatar,
                   (SELECT SUBSTRING_INDEX(GROUP_CONCAT(mu.avatar
                        ORDER BY mm.role ASC, mm.join_time ASC SEPARATOR ','), ',', 9)
                      FROM im_group_member mm
                      JOIN `sys_user` mu ON mu.user_id = mm.user_id
                       AND mu.avatar IS NOT NULL AND mu.avatar != ''
                     WHERE mm.group_id = g.id AND mm.status = '0') AS member_avatars,
                   g.owner_id,
                   o.nick_name AS owner_nick_name,
                   g.member_count,
                   (SELECT COUNT(*) FROM im_group_message x
                     WHERE x.group_id = g.id AND x.del_flag = '0') AS message_count,
                   m.content AS last_message_content,
                   m.msg_type AS last_message_type,
                   g.last_message_time,
                   g.create_time,
                   g.status
              FROM im_group g
              LEFT JOIN `sys_user` o ON o.user_id = g.owner_id
              LEFT JOIN im_group_message m ON m.id = g.last_message_id
             WHERE g.del_flag = '0'
               <if test="keyword != null and keyword != ''">
                 AND (g.group_name LIKE CONCAT('%', #{keyword}, '%')
                      OR o.nick_name LIKE CONCAT('%', #{keyword}, '%')
                      OR o.user_name LIKE CONCAT('%', #{keyword}, '%'))
               </if>
               <if test="beginTime != null">
                 AND COALESCE(g.last_message_time, g.create_time) &gt;= #{beginTime}
               </if>
               <if test="endTime != null">
                 AND COALESCE(g.last_message_time, g.create_time) &lt;= #{endTime}
               </if>
             ORDER BY COALESCE(g.last_message_time, g.create_time) DESC, g.id DESC
            </script>
            """)
    Page<ImMonitorGroupVO> selectGroupPage(Page<ImMonitorGroupVO> page,
                                           @Param("keyword") String keyword,
                                           @Param("beginTime") LocalDateTime beginTime,
                                           @Param("endTime") LocalDateTime endTime);

    /**
     * 群消息审计分页（DESC：第 1 页即最新一页）。
     * 管理员视角不带入群水位（join_message_id 只约束门户端成员本人）；
     * receiver_id/msg_status 恒为 NULL——群聊无单接收者送达语义。
     */
    @Select("""
            SELECT m.id AS msg_id,
                   m.group_id AS conversation_id,
                   m.sender_id,
                   u.nick_name AS sender_nick_name,
                   u.avatar AS sender_avatar,
                   NULL AS receiver_id,
                   m.content,
                   m.msg_type,
                   m.mention_json,
                   NULL AS msg_status,
                   m.send_time
              FROM im_group_message m
              LEFT JOIN `sys_user` u ON u.user_id = m.sender_id
             WHERE m.group_id = #{groupId}
               AND m.del_flag = '0'
             ORDER BY m.id DESC
            """)
    Page<ImMonitorMessageVO> selectGroupMessagePage(Page<ImMonitorMessageVO> page,
                                                    @Param("groupId") Long groupId);
}
