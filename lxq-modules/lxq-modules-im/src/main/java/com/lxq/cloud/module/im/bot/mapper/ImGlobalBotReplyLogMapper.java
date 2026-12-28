package com.lxq.cloud.module.im.bot.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lxq.cloud.module.im.bot.entity.ImGlobalBotReplyLog;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 全局机器人实际回复与配置变更日志 Mapper。
 */
public interface ImGlobalBotReplyLogMapper extends BaseMapper<ImGlobalBotReplyLog>
{
    @Select("""
            <script>
            SELECT *
              FROM im_global_bot_reply_log
             <where>
               <if test="logType != null and logType != ''">
                 log_type = #{logType}
               </if>
             </where>
             ORDER BY create_time DESC, id DESC
             LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<ImGlobalBotReplyLog> selectPageByType(@Param("logType") String logType,
                                               @Param("offset") long offset,
                                               @Param("limit") long limit);

    @Select("""
            <script>
            SELECT COUNT(*)
              FROM im_global_bot_reply_log
             <where>
               <if test="logType != null and logType != ''">
                 log_type = #{logType}
               </if>
             </where>
            </script>
            """)
    long countByType(@Param("logType") String logType);

    @Select("""
            SELECT COUNT(*)
              FROM im_global_bot_reply_log
             WHERE log_type = 'reply'
               AND create_time >= #{since}
            """)
    long countRepliesSince(@Param("since") LocalDateTime since);

    @Select("""
            SELECT COUNT(*)
              FROM im_global_bot_reply_log
             WHERE log_type = 'reply'
               AND trigger_type IN ('ai_proactive', 'risk_alert', 'followup')
               AND create_time >= #{since}
            """)
    long countProactiveRepliesSince(@Param("since") LocalDateTime since);

    @Select("""
            SELECT COUNT(*)
              FROM im_global_bot_reply_log
             WHERE log_type = 'reply'
               AND trigger_type = 'followup'
               AND create_time >= #{since}
            """)
    long countFollowupRepliesSince(@Param("since") LocalDateTime since);

    @Select("""
            SELECT COUNT(*)
              FROM im_global_bot_reply_log
             WHERE log_type = 'reply'
               AND feedback = 'helpful'
               AND create_time >= #{since}
            """)
    long countHelpfulSince(@Param("since") LocalDateTime since);

    @Select("""
            SELECT COUNT(*)
              FROM im_global_bot_reply_log
             WHERE log_type = 'reply'
               AND feedback IN ('helpful', 'unwanted')
               AND create_time >= #{since}
            """)
    long countRatedSince(@Param("since") LocalDateTime since);

    @Update("UPDATE im_global_bot_reply_log SET feedback = #{feedback} WHERE id = #{id} AND log_type = 'reply'")
    int updateFeedback(@Param("id") Long id, @Param("feedback") String feedback);
}
