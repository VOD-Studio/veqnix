package com.lxq.cloud.module.ai.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lxq.cloud.module.ai.entity.AiGenerationJob;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

public interface AiGenerationJobMapper extends BaseMapper<AiGenerationJob>
{
    @Select("SELECT * FROM ai_generation_job WHERE user_id = #{userId} AND client_request_id = #{requestId}")
    AiGenerationJob byRequest(@Param("userId") Long userId, @Param("requestId") String requestId);

    @Select("SELECT * FROM ai_generation_job WHERE session_id = #{sessionId} ORDER BY id")
    List<AiGenerationJob> bySession(Long sessionId);

    @Select("SELECT COUNT(*) FROM ai_generation_job WHERE session_id = #{sessionId} AND status IN ('pending', 'streaming')")
    int countActive(Long sessionId);

    @Select("SELECT * FROM ai_generation_job WHERE id = #{id} FOR UPDATE")
    AiGenerationJob byIdForUpdate(Long id);

    @Select("SELECT * FROM ai_generation_job WHERE status = 'pending' ORDER BY id LIMIT #{limit}")
    List<AiGenerationJob> pending(int limit);

    @Update("""
            UPDATE ai_generation_job
            SET status = 'streaming', version = version + 1,
                lease_until = TIMESTAMPADD(SECOND, 30, NOW(3)),
                deadline = TIMESTAMPADD(SECOND, #{timeoutSeconds}, NOW(3)), update_time = NOW(3)
            WHERE id = #{id} AND attempt = #{attempt} AND status = 'pending'
            """)
    int claim(@Param("id") Long id, @Param("attempt") int attempt, @Param("timeoutSeconds") int timeoutSeconds);

    @Update("""
            UPDATE ai_generation_job SET lease_until = TIMESTAMPADD(SECOND, 30, NOW(3))
            WHERE id = #{id} AND attempt = #{attempt} AND status = 'streaming'
              AND lease_until > NOW(3) AND deadline > NOW(3)
            """)
    int heartbeat(@Param("id") Long id, @Param("attempt") int attempt);

    @Update("""
            UPDATE ai_generation_job SET status = 'failed', version = version + 1, update_time = NOW(3),
                error_message = '生成执行中断或超时，可重试。', lease_until = NULL, deadline = NULL
            WHERE status = 'streaming' AND (lease_until <= NOW(3) OR deadline <= NOW(3))
            """)
    int failExpired();

    @Select("""
            SELECT COUNT(*) FROM ai_generation_job
            WHERE id = #{id} AND attempt = #{attempt} AND status = 'streaming'
              AND lease_until > NOW(3) AND deadline > NOW(3)
            """)
    int isRunning(@Param("id") Long id, @Param("attempt") int attempt);

    @Update("""
            UPDATE ai_generation_job j JOIN ai_message m ON m.id = j.message_id
            SET m.content = CONCAT(COALESCE(m.content, ''), COALESCE(#{content}, '')),
                m.reasoning_content = CONCAT(COALESCE(m.reasoning_content, ''), COALESCE(#{reasoning}, '')),
                m.steps_json = COALESCE(#{steps}, m.steps_json), m.update_time = NOW(),
                j.action_token = COALESCE(#{actionToken}, j.action_token),
                j.version = j.version + 1, j.update_time = NOW(3)
            WHERE j.id = #{id} AND j.attempt = #{attempt} AND j.status = 'streaming'
              AND j.lease_until > NOW(3) AND j.deadline > NOW(3) AND m.del_flag = '0'
            """)
    int append(@Param("id") Long id, @Param("attempt") int attempt, @Param("content") String content,
               @Param("reasoning") String reasoning, @Param("steps") String steps,
               @Param("actionToken") String actionToken);

    @Update("""
            UPDATE ai_generation_job j JOIN ai_message m ON m.id = j.message_id
            SET j.status = 'completed', j.version = j.version + 1, j.update_time = NOW(3),
                j.lease_until = NULL, j.deadline = NULL, m.token_usage = #{tokens}, m.update_time = NOW()
            WHERE j.id = #{id} AND j.attempt = #{attempt} AND j.status = 'streaming'
              AND j.lease_until > NOW(3) AND j.deadline > NOW(3) AND m.del_flag = '0'
            """)
    int complete(@Param("id") Long id, @Param("attempt") int attempt, @Param("tokens") int tokens);

    @Update("""
            UPDATE ai_generation_job SET status = 'failed', version = version + 1, update_time = NOW(3),
                error_message = #{error}, lease_until = NULL, deadline = NULL
            WHERE id = #{id} AND attempt = #{attempt} AND status = 'streaming'
            """)
    int fail(@Param("id") Long id, @Param("attempt") int attempt, @Param("error") String error);

    @Update("""
            UPDATE ai_generation_job SET status = 'canceled', version = version + 1, update_time = NOW(3),
                lease_until = NULL, deadline = NULL
            WHERE id = #{id} AND status IN ('pending', 'streaming')
            """)
    int cancel(Long id);

    @Update("""
            UPDATE ai_generation_job j JOIN ai_message m ON m.id = j.message_id
            SET j.status = 'pending', j.version = j.version + 1, j.attempt = j.attempt + 1,
                j.error_message = NULL, j.update_time = NOW(3), m.content = '', m.reasoning_content = NULL,
                m.steps_json = NULL, m.token_usage = 0, m.update_time = NOW()
            WHERE j.id = #{id} AND j.status = 'failed' AND j.version = #{version} AND m.del_flag = '0'
            """)
    int retry(@Param("id") Long id, @Param("version") long version);
}
