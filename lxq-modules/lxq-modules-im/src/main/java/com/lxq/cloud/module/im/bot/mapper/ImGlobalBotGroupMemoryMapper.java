package com.lxq.cloud.module.im.bot.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lxq.cloud.module.im.bot.entity.ImGlobalBotGroupMemory;
import com.lxq.cloud.module.im.bot.vo.GlobalBotGroupMemoryVO;
import com.lxq.cloud.module.im.group.entity.ImGroupMessage;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.Collection;
import java.util.List;

/**
 * 全站群聊长期记忆档案 Mapper（自动排除跨站私聊与镜像群）。
 */
public interface ImGlobalBotGroupMemoryMapper extends BaseMapper<ImGlobalBotGroupMemory>
{
    /** 本地群、共享房间及归档后本地会话是不同的可见范围。镜像、私聊和已解散群无写入入口。 */
    @Select("""
            SELECT CASE WHEN fr.group_id IS NULL THEN 'local'
                        WHEN fr.archived = 1 THEN CONCAT('archived:', fr.federation_room_id)
                        ELSE CONCAT('shared:', fr.federation_room_id) END
              FROM im_group g LEFT JOIN im_federation_room fr ON fr.group_id = g.id
             WHERE g.id = #{groupId} AND g.del_flag = '0' AND g.status = '0'
               AND (fr.group_id IS NULL OR (fr.role = 'owner' AND fr.kind <> 'direct'))
            """)
    String audience(@Param("groupId") Long groupId);

    @Select("""
            SELECT role FROM im_group_member
             WHERE group_id=#{groupId} AND user_id=#{userId} AND status='0'
               AND (muted=0 OR federation_muted_until <= CURRENT_TIMESTAMP(3))
            """)
    Integer activeRole(@Param("groupId") Long groupId, @Param("userId") Long userId);

    /** 仅用于核对已经过 visibleSources 筛选的声明；引用消息只取本人写的 text。 */
    @Select("""
            SELECT m.sender_id AS senderId, m.msg_type AS msgType, m.content
              FROM im_group_message m
             WHERE m.group_id=#{groupId} AND m.id=#{messageId} AND m.msg_type IN (1,5)
               AND m.del_flag='0' AND m.sender_hidden=0
            """)
    ImGroupMessage declarationSource(@Param("groupId") Long groupId, @Param("messageId") Long messageId);

    /** 记忆可影响全群回复。只有全体现有成员仍可见的文字才可继续作为依据。 */
    @Select("""
            <script>
            SELECT m.id FROM im_group_message m
             WHERE m.group_id=#{groupId} AND m.del_flag='0' AND m.sender_hidden=0 AND m.msg_type IN (1,5)
               AND m.id IN <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
               AND m.id > (SELECT COALESCE(MAX(join_message_id),0) FROM im_group_member
                             WHERE group_id=#{groupId} AND status='0')
               AND NOT EXISTS (SELECT 1 FROM im_group_message_hidden h WHERE h.message_id=m.id)
               <if test="senderId != null">AND m.sender_id=#{senderId}</if>
               <if test="shared">
               AND EXISTS (SELECT 1 FROM im_federation_message f WHERE f.message_id=m.id AND f.group_id=m.group_id
                           AND f.seq IS NOT NULL AND f.federation_id IS NOT NULL AND f.edited=0)
               </if>
            </script>
            """)
    List<Long> visibleSources(@Param("groupId") Long groupId, @Param("ids") Collection<Long> ids,
                              @Param("shared") boolean shared, @Param("senderId") Long senderId);

    /** 模型调用期间不持有数据库锁。手工更正、撤销、锁定或新样本都使旧的分析结果失效。 */
    @Update("""
            UPDATE im_global_bot_group_memory
               SET group_summary=#{row.groupSummary}, group_rules=#{row.groupRules}, key_facts=#{row.keyFacts},
                   memory_tags=#{row.memoryTags}, sample_messages=#{row.sampleMessages}, pending_samples=#{row.pendingSamples},
                   last_analyzed_at=#{row.lastAnalyzedAt}, update_time=#{row.updateTime}
             WHERE group_id=#{row.groupId} AND manual_locked=0
               AND update_time=#{before.updateTime} AND BINARY sample_messages <=> BINARY #{before.sampleMessages}
               AND BINARY group_summary=BINARY #{before.groupSummary} AND BINARY group_rules=BINARY #{before.groupRules}
               AND BINARY key_facts=BINARY #{before.keyFacts} AND BINARY memory_tags=BINARY #{before.memoryTags}
            """)
    int applyAnalysis(@Param("row") ImGlobalBotGroupMemory row, @Param("before") ImGlobalBotGroupMemory before);

    @Select("""
            <script>
            SELECT g.id AS group_id,
                   g.group_name,
                   COALESCE(g.group_avatar, '') AS group_avatar,
                   COALESCE(g.member_count, 0) AS member_count,
                   COALESCE(g.announcement, '') AS announcement,
                   COALESCE(m.group_summary, '') AS group_summary,
                   COALESCE(m.group_rules, '') AS group_rules,
                   COALESCE(m.key_facts, '') AS key_facts,
                   COALESCE(m.memory_tags, '') AS memory_tags,
                   m.sample_messages,
                   COALESCE(m.message_count, 0) AS message_count,
                   COALESCE(m.pending_samples, 0) AS pending_samples,
                   COALESCE(m.manual_locked, 0) AS manual_locked,
                   (m.group_id IS NOT NULL AND (m.group_summary &lt;&gt; '' OR m.group_rules &lt;&gt; '' OR m.key_facts &lt;&gt; '')) AS memorized,
                   m.last_interacted_at,
                   m.last_analyzed_at,
                   m.update_time
              FROM `im_group` g
              LEFT JOIN im_global_bot_group_memory m ON m.group_id = g.id
              LEFT JOIN im_federation_room fr ON fr.group_id = g.id
             WHERE g.del_flag = '0'
               AND g.status = '0'
               AND (fr.group_id IS NULL OR (fr.role = 'owner' AND fr.kind &lt;&gt; 'direct'))
               <if test="onlyMemorized">
                 AND m.group_id IS NOT NULL
                 AND (m.group_summary &lt;&gt; '' OR m.group_rules &lt;&gt; '' OR m.key_facts &lt;&gt; '')
               </if>
               <if test="keyword != null and keyword != ''">
                 AND (LOWER(g.group_name) LIKE CONCAT('%', LOWER(#{keyword}), '%')
                      OR LOWER(COALESCE(m.memory_tags, '')) LIKE CONCAT('%', LOWER(#{keyword}), '%')
                      OR LOWER(COALESCE(m.group_summary, '')) LIKE CONCAT('%', LOWER(#{keyword}), '%')
                      OR LOWER(COALESCE(m.group_rules, '')) LIKE CONCAT('%', LOWER(#{keyword}), '%')
                      OR LOWER(COALESCE(m.key_facts, '')) LIKE CONCAT('%', LOWER(#{keyword}), '%'))
               </if>
             ORDER BY (m.group_id IS NOT NULL AND (m.group_summary &lt;&gt; '' OR m.group_rules &lt;&gt; '' OR m.key_facts &lt;&gt; '')) DESC,
                      COALESCE(m.last_interacted_at, m.update_time, g.update_time) DESC,
                      g.id ASC
            </script>
            """)
    Page<GlobalBotGroupMemoryVO> selectGroupMemoryPage(Page<GlobalBotGroupMemoryVO> page,
                                                       @Param("keyword") String keyword,
                                                       @Param("onlyMemorized") boolean onlyMemorized);

    @Select("""
            SELECT g.id AS group_id,
                   g.group_name,
                   COALESCE(g.group_avatar, '') AS group_avatar,
                   COALESCE(g.member_count, 0) AS member_count,
                   COALESCE(g.announcement, '') AS announcement,
                   COALESCE(m.group_summary, '') AS group_summary,
                   COALESCE(m.group_rules, '') AS group_rules,
                   COALESCE(m.key_facts, '') AS key_facts,
                   COALESCE(m.memory_tags, '') AS memory_tags,
                   m.sample_messages,
                   COALESCE(m.message_count, 0) AS message_count,
                   COALESCE(m.pending_samples, 0) AS pending_samples,
                   COALESCE(m.manual_locked, 0) AS manual_locked,
                   (m.group_id IS NOT NULL AND (m.group_summary <> '' OR m.group_rules <> '' OR m.key_facts <> '')) AS memorized,
                   m.last_interacted_at,
                   m.last_analyzed_at,
                   m.update_time
              FROM `im_group` g
              LEFT JOIN im_global_bot_group_memory m ON m.group_id = g.id
              LEFT JOIN im_federation_room fr ON fr.group_id = g.id
             WHERE g.id = #{groupId}
               AND g.del_flag = '0'
               AND g.status = '0'
               AND (fr.group_id IS NULL OR (fr.role = 'owner' AND fr.kind <> 'direct'))
             LIMIT 1
            """)
    GlobalBotGroupMemoryVO selectGroupMemoryDetail(@Param("groupId") Long groupId);

    @Select("""
            SELECT COUNT(*)
              FROM im_global_bot_group_memory m
              INNER JOIN `im_group` g ON g.id = m.group_id
              LEFT JOIN im_federation_room fr ON fr.group_id = g.id
             WHERE g.del_flag = '0'
               AND g.status = '0'
               AND (fr.group_id IS NULL OR (fr.role = 'owner' AND fr.kind <> 'direct'))
               AND (m.group_summary <> '' OR m.group_rules <> '' OR m.key_facts <> '')
            """)
    long countMemorizedGroups();

    @Select("""
            SELECT COUNT(*)
              FROM im_global_bot_group_memory m
              INNER JOIN `im_group` g ON g.id = m.group_id
              LEFT JOIN im_federation_room fr ON fr.group_id = g.id
             WHERE g.del_flag = '0'
               AND g.status = '0'
               AND (fr.group_id IS NULL OR (fr.role = 'owner' AND fr.kind <> 'direct'))
               AND m.manual_locked = 1
            """)
    long countLockedGroupMemories();
}
