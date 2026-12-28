package com.lxq.cloud.module.im.bot.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lxq.cloud.module.im.bot.entity.ImGlobalBotGroupOverride;
import com.lxq.cloud.module.im.bot.vo.GlobalBotGroupOverrideVO;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 全局机器人群级例外 Mapper（自动排除跨站 1v1 私聊与镜像群）。
 */
public interface ImGlobalBotGroupOverrideMapper extends BaseMapper<ImGlobalBotGroupOverride>
{
    @Select("""
            SELECT o.group_id,
                   g.group_name,
                   COALESCE(g.member_count, 0) AS member_count,
                   o.override_mode,
                   o.remark,
                   o.update_time
              FROM im_global_bot_group_override o
              INNER JOIN `im_group` g ON g.id = o.group_id
              LEFT JOIN im_federation_room fr ON fr.group_id = g.id
             WHERE g.del_flag = '0'
               AND g.status = '0'
               AND (fr.group_id IS NULL OR (fr.role = 'owner' AND fr.kind <> 'direct'))
             ORDER BY o.update_time DESC
            """)
    List<GlobalBotGroupOverrideVO> selectAllWithGroupInfo();

    @Select("""
            SELECT COUNT(*)
              FROM `im_group` g
              LEFT JOIN im_federation_room fr ON fr.group_id = g.id
             WHERE g.del_flag = '0'
               AND g.status = '0'
               AND (fr.group_id IS NULL OR (fr.role = 'owner' AND fr.kind <> 'direct'))
            """)
    long countActiveGroups();

    @Select("""
            SELECT COUNT(*)
              FROM `im_group` g
              LEFT JOIN im_federation_room fr ON fr.group_id = g.id
             WHERE g.id = #{groupId}
               AND g.del_flag = '0'
               AND g.status = '0'
               AND (fr.group_id IS NULL OR (fr.role = 'owner' AND fr.kind <> 'direct'))
            """)
    int existsActiveBotGroup(@Param("groupId") Long groupId);

    @Select("""
            <script>
            SELECT g.id AS group_id,
                   g.group_name,
                   COALESCE(g.member_count, 0) AS member_count
              FROM `im_group` g
              LEFT JOIN im_federation_room fr ON fr.group_id = g.id
             WHERE g.del_flag = '0'
               AND g.status = '0'
               AND (fr.group_id IS NULL OR (fr.role = 'owner' AND fr.kind &lt;&gt; 'direct'))
               <if test="keyword != null and keyword != ''">
                 AND LOWER(g.group_name) LIKE CONCAT('%', LOWER(#{keyword}), '%')
               </if>
             ORDER BY g.update_time DESC
             LIMIT 30
            </script>
            """)
    List<GlobalBotGroupOverrideVO> searchActiveGroups(@Param("keyword") String keyword);
}
