package com.lxq.cloud.module.im.bot.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lxq.cloud.module.im.bot.entity.ImGlobalBotGroupOverride;
import com.lxq.cloud.module.im.bot.vo.GlobalBotGroupOverrideVO;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 全局机器人群级例外 Mapper。
 */
public interface ImGlobalBotGroupOverrideMapper extends BaseMapper<ImGlobalBotGroupOverride>
{
    @Select("""
            SELECT o.group_id,
                   COALESCE(g.group_name, CONCAT('群聊 #', o.group_id)) AS group_name,
                   COALESCE(g.member_count, 0) AS member_count,
                   o.override_mode,
                   o.remark,
                   o.update_time
              FROM im_global_bot_group_override o
              LEFT JOIN im_group g ON g.id = o.group_id
             ORDER BY o.update_time DESC
            """)
    List<GlobalBotGroupOverrideVO> selectAllWithGroupInfo();

    @Select("SELECT COUNT(*) FROM im_group WHERE del_flag = '0' AND status = '0'")
    long countActiveGroups();

    @Select("""
            SELECT id AS group_id,
                   group_name,
                   COALESCE(member_count, 0) AS member_count
              FROM im_group
             WHERE del_flag = '0'
               AND status = '0'
               AND (#{keyword} IS NULL OR #{keyword} = '' OR group_name LIKE CONCAT('%', #{keyword}, '%'))
             ORDER BY update_time DESC
             LIMIT 30
            """)
    List<GlobalBotGroupOverrideVO> searchActiveGroups(@Param("keyword") String keyword);
}
