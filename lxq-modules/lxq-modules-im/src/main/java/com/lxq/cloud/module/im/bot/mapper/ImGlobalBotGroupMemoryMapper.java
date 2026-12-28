package com.lxq.cloud.module.im.bot.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lxq.cloud.module.im.bot.entity.ImGlobalBotGroupMemory;
import com.lxq.cloud.module.im.bot.vo.GlobalBotGroupMemoryVO;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 全站群聊长期记忆档案 Mapper（自动排除跨站私聊与镜像群）。
 */
public interface ImGlobalBotGroupMemoryMapper extends BaseMapper<ImGlobalBotGroupMemory>
{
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
