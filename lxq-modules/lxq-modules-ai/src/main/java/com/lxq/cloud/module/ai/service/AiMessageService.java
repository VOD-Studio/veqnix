package com.lxq.cloud.module.ai.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lxq.cloud.module.ai.entity.AiMessage;
import com.lxq.cloud.module.ai.mapper.AiMessageMapper;
import com.lxq.cloud.module.ai.vo.AiTrendVo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * AI 消息服务
 *
 * @author lxq
 */
@Service
public class AiMessageService
{
    private static final Logger log = LoggerFactory.getLogger(AiMessageService.class);

    private final AiMessageMapper messageMapper;

    public boolean saveFeedback(Long userId, Long messageId, String reason, String detail)
    {
        return messageMapper.saveFeedback(userId, messageId, reason, detail) > 0;
    }

    private final Map<String, ? extends DataSource> businessDataSources;

    public AiMessageService(AiMessageMapper messageMapper,
                            @Qualifier("aiBusinessDataSources") Map<String, ? extends DataSource> businessDataSources)
    {
        this.messageMapper = messageMapper;
        this.businessDataSources = businessDataSources;
    }

    public void save(AiMessage message)
    {
        message.setDelFlag("0");
        messageMapper.insert(message);
    }

    public List<AiMessage> listBySession(Long sessionId)
    {
        return listBySession(sessionId, false);
    }

    /** 兼容旧逻辑批量标记为删除的会话消息，供后台回放。 */
    public List<AiMessage> listForOverview(Long sessionId)
    {
        return listBySession(sessionId, true);
    }

    private List<AiMessage> listBySession(Long sessionId, boolean includeDeleted)
    {
        return messageMapper.selectList(new LambdaQueryWrapper<AiMessage>()
                .eq(AiMessage::getSessionId, sessionId)
                .eq(!includeDeleted, AiMessage::getDelFlag, "0")
                .orderByAsc(AiMessage::getId));
    }

    /** 取会话内最近 limit 条消息（含最新的）作为上下文，时间正序 */
    public List<AiMessage> recentContext(Long sessionId, int limit)
    {
        return recentContext(sessionId, limit, null);
    }

    public List<AiMessage> recentContext(Long sessionId, int limit, Long beforeMessageId)
    {
        List<AiMessage> desc = messageMapper.selectList(completedContext(sessionId)
                .lt(beforeMessageId != null, AiMessage::getId, beforeMessageId)
                .orderByDesc(AiMessage::getId)
                .last("LIMIT " + Math.max(1, limit)));
        java.util.Collections.reverse(desc);
        return desc;
    }

    /** 从摘要游标向后取一批，避免每轮重新读取整段会话。 */
    List<AiMessage> contextBatch(Long sessionId, long afterId, int limit)
    {
        return messageMapper.selectList(completedContext(sessionId)
                .gt(AiMessage::getId, afterId)
                .orderByAsc(AiMessage::getId)
                .last("LIMIT " + Math.max(1, limit)));
    }

    private LambdaQueryWrapper<AiMessage> completedContext(Long sessionId)
    {
        // 任务提交时提问与回答占位同时落库，失败或取消后两者都应排除。旧 SSE 对话没有任务行。
        return new LambdaQueryWrapper<AiMessage>()
                .select(AiMessage::getId, AiMessage::getSessionId, AiMessage::getUserId,
                        AiMessage::getRole, AiMessage::getContent, AiMessage::getAttachments)
                .eq(AiMessage::getSessionId, sessionId)
                .eq(AiMessage::getDelFlag, "0")
                .in(AiMessage::getRole, "user", "assistant")
                .exists("SELECT 1 FROM ai_session s WHERE s.id = ai_message.session_id "
                        + "AND s.user_id = ai_message.user_id AND s.del_flag = '0'")
                .notExists("SELECT 1 FROM ai_generation_job j WHERE j.session_id = ai_message.session_id "
                        + "AND j.status <> 'completed' AND (j.message_id = ai_message.id OR j.user_message_id = ai_message.id)");
    }

    public Page<AiMessage> pageBySession(Long sessionId, int pageNum, int pageSize)
    {
        return messageMapper.selectPage(new Page<>(pageNum, pageSize),
                new LambdaQueryWrapper<AiMessage>()
                        .eq(AiMessage::getSessionId, sessionId)
                        .eq(AiMessage::getDelFlag, "0")
                        .orderByAsc(AiMessage::getId));
    }

    public List<Map<String, Object>> tokenByUser(int limit)
    {
        return withUserNames(messageMapper.tokenByUser(limit));
    }

    public List<Map<String, Object>> callsByUser(int limit)
    {
        return withUserNames(messageMapper.callsByUser(limit));
    }

    public List<AiTrendVo> callTrend(String startDate)
    {
        return messageMapper.callTrend(startDate);
    }

    public List<AiTrendVo> tokenTrend(String startDate)
    {
        return messageMapper.tokenTrend(startDate);
    }

    /** 看板用：按 userId 补充平台 sys_user 的登录名（跨库，走 platform 只读池） */
    private List<Map<String, Object>> withUserNames(List<Map<String, Object>> list)
    {
        Map<Long, String> names = platformUserNames();
        for (Map<String, Object> row : list)
        {
            Object uid = row.get("userId");
            Long userId = uid == null ? null : Long.valueOf(uid.toString());
            row.put("userName", names.getOrDefault(userId, "用户" + userId));
        }
        return list;
    }

    private Map<Long, String> platformUserNames()
    {
        Map<Long, String> names = new HashMap<>();
        DataSource ds = businessDataSources.get("platform");
        if (ds == null)
        {
            return names;
        }
        try (Connection conn = ds.getConnection();
             Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT user_id, user_name FROM sys_user WHERE del_flag = '0'"))
        {
            while (rs.next())
            {
                names.put(rs.getLong(1), rs.getString(2));
            }
        }
        catch (Exception e)
        {
            log.warn("[AI-Dashboard] 读平台用户名失败: {}", e.getMessage());
        }
        return names;
    }
}
