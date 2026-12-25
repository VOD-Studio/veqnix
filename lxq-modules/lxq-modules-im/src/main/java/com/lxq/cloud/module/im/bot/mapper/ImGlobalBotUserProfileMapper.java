package com.lxq.cloud.module.im.bot.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lxq.cloud.module.im.bot.entity.ImGlobalBotUserProfile;
import com.lxq.cloud.module.im.bot.vo.GlobalBotUserProfileVO;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 全站用户性格与说话风格档案 Mapper。
 */
public interface ImGlobalBotUserProfileMapper extends BaseMapper<ImGlobalBotUserProfile>
{
    @Select("""
            <script>
            SELECT u.user_id,
                   u.user_name,
                   u.nick_name,
                   u.avatar,
                   COALESCE(p.personality_summary, '') AS personality_summary,
                   COALESCE(p.speaking_style, '') AS speaking_style,
                   COALESCE(p.style_tags, '') AS style_tags,
                   COALESCE(p.mirror_prompt, '') AS mirror_prompt,
                   p.sample_utterances,
                   COALESCE(p.message_count, 0) AS message_count,
                   COALESCE(p.pending_samples, 0) AS pending_samples,
                   COALESCE(p.manual_locked, 0) AS manual_locked,
                   (p.user_id IS NOT NULL) AS profiled,
                   p.last_interacted_at,
                   p.last_analyzed_at,
                   p.update_time
              FROM `sys_user` u
              LEFT JOIN im_global_bot_user_profile p ON p.user_id = u.user_id
             WHERE u.del_flag = '0'
               AND u.status = '0'
               AND u.user_type != '01'
               AND u.user_name != 'lxq_global_bot'
               <if test="onlyProfiled">
                 AND p.user_id IS NOT NULL
               </if>
               <if test="keyword != null and keyword != ''">
                 AND (u.user_name LIKE CONCAT('%', #{keyword}, '%')
                      OR u.nick_name LIKE CONCAT('%', #{keyword}, '%')
                      OR p.style_tags LIKE CONCAT('%', #{keyword}, '%')
                      OR p.personality_summary LIKE CONCAT('%', #{keyword}, '%')
                      OR p.speaking_style LIKE CONCAT('%', #{keyword}, '%'))
               </if>
             ORDER BY (p.user_id IS NOT NULL) DESC,
                      COALESCE(p.last_interacted_at, p.update_time) DESC,
                      u.user_id ASC
            </script>
            """)
    Page<GlobalBotUserProfileVO> selectProfilePage(Page<GlobalBotUserProfileVO> page,
                                                   @Param("keyword") String keyword,
                                                   @Param("onlyProfiled") boolean onlyProfiled);

    @Select("""
            SELECT u.user_id,
                   u.user_name,
                   u.nick_name,
                   u.avatar,
                   COALESCE(p.personality_summary, '') AS personality_summary,
                   COALESCE(p.speaking_style, '') AS speaking_style,
                   COALESCE(p.style_tags, '') AS style_tags,
                   COALESCE(p.mirror_prompt, '') AS mirror_prompt,
                   p.sample_utterances,
                   COALESCE(p.message_count, 0) AS message_count,
                   COALESCE(p.pending_samples, 0) AS pending_samples,
                   COALESCE(p.manual_locked, 0) AS manual_locked,
                   (p.user_id IS NOT NULL) AS profiled,
                   p.last_interacted_at,
                   p.last_analyzed_at,
                   p.update_time
              FROM `sys_user` u
              LEFT JOIN im_global_bot_user_profile p ON p.user_id = u.user_id
             WHERE u.user_id = #{userId}
               AND u.del_flag = '0'
               AND u.status = '0'
             LIMIT 1
            """)
    GlobalBotUserProfileVO selectProfileDetail(@Param("userId") Long userId);

    @Select("SELECT COUNT(*) FROM `sys_user` WHERE del_flag = '0' AND status = '0' AND user_type != '01' AND user_name != 'lxq_global_bot'")
    long countActiveHumanUsers();

    @Select("SELECT COUNT(*) FROM im_global_bot_user_profile WHERE personality_summary <> '' OR speaking_style <> '' OR mirror_prompt <> ''")
    long countProfiledUsers();

    @Select("SELECT COUNT(*) FROM im_global_bot_user_profile WHERE manual_locked = 1")
    long countLockedUsers();

    @Select("SELECT COALESCE(SUM(message_count), 0) FROM im_global_bot_user_profile")
    long sumTotalSamples();
}
