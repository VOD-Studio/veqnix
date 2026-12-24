package com.lxq.cloud.module.ai.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lxq.cloud.module.ai.entity.AiAgentAction;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface AiAgentActionMapper extends BaseMapper<AiAgentAction>
{
    @Update("UPDATE ai_agent_action SET action_status='EXECUTING', confirmed_at=NOW(), "
            + "confirmation_method=#{method}, update_time=NOW() "
            + "WHERE action_token=#{token} AND actor_user_id=#{actorUserId} AND action_status='PENDING' "
            + "AND expires_at > NOW() AND EXISTS (SELECT 1 FROM ai_session s "
            + "WHERE s.id=ai_agent_action.session_id AND s.user_id=#{actorUserId} AND s.del_flag='0')")
    int claimForExecution(@Param("token") String token,
                          @Param("actorUserId") Long actorUserId,
                          @Param("method") String method);

    @Update("UPDATE ai_agent_action SET action_status='CANCELLED', confirmation_method=#{method}, update_time=NOW() "
            + "WHERE action_token=#{token} AND actor_user_id=#{actorUserId} AND action_status='PENDING'")
    int cancelPending(@Param("token") String token,
                      @Param("actorUserId") Long actorUserId,
                      @Param("method") String method);

    @Update("UPDATE ai_agent_action SET action_status='EXPIRED', update_time=NOW() "
            + "WHERE action_token=#{token} AND actor_user_id=#{actorUserId} AND action_status='PENDING'")
    int expirePending(@Param("token") String token, @Param("actorUserId") Long actorUserId);
}
