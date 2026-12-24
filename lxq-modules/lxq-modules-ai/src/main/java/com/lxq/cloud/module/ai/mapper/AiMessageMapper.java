package com.lxq.cloud.module.ai.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lxq.cloud.module.ai.entity.AiMessage;
import com.lxq.cloud.module.ai.vo.AiTrendVo;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.util.Map;

/**
 * AiMessage Mapper（含调用统计）
 *
 * @author lxq
 */
@Mapper
public interface AiMessageMapper extends BaseMapper<AiMessage>
{
    @Select("SELECT user_id AS userId, IFNULL(SUM(token_usage),0) AS totalTokens FROM ai_message "
            + "WHERE del_flag='0' GROUP BY user_id ORDER BY totalTokens DESC LIMIT #{limit}")
    List<Map<String, Object>> tokenByUser(@Param("limit") int limit);

    @Select("SELECT user_id AS userId, COUNT(*) AS callCount FROM ai_message "
            + "WHERE del_flag='0' AND role='user' GROUP BY user_id ORDER BY callCount DESC LIMIT #{limit}")
    List<Map<String, Object>> callsByUser(@Param("limit") int limit);

    @Select("SELECT DATE_FORMAT(create_time,'%Y-%m-%d') AS day, COUNT(*) AS count "
            + "FROM ai_message WHERE del_flag='0' AND role='user' AND create_time >= #{startDate} "
            + "GROUP BY DATE_FORMAT(create_time,'%Y-%m-%d') ORDER BY day")
    List<AiTrendVo> callTrend(@Param("startDate") String startDate);

    @Select("SELECT DATE_FORMAT(create_time,'%Y-%m-%d') AS day, IFNULL(SUM(token_usage),0) AS count "
            + "FROM ai_message WHERE del_flag='0' AND create_time >= #{startDate} "
            + "GROUP BY DATE_FORMAT(create_time,'%Y-%m-%d') ORDER BY day")
    List<AiTrendVo> tokenTrend(@Param("startDate") String startDate);
}
