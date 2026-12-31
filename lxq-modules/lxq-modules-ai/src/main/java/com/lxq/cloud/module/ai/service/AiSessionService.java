package com.lxq.cloud.module.ai.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.lxq.cloud.module.ai.entity.AiSession;
import com.lxq.cloud.module.ai.mapper.AiSessionMapper;
import com.lxq.common.core.exception.ServiceException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * AI 会话服务
 *
 * @author lxq
 */
@Service
@RequiredArgsConstructor
public class AiSessionService
{
    private final AiSessionMapper sessionMapper;

    public AiSession create(Long userId, String name)
    {
        String normalizedName = name == null ? "" : name.trim();
        if (normalizedName.isEmpty())
        {
            normalizedName = "新会话";
        }
        AiSession s = new AiSession();
        s.setUserId(userId);
        s.setSessionName(normalizedName.length() > 20 ? normalizedName.substring(0, 20) : normalizedName);
        s.setMessageCount(0);
        s.setStatus("0");
        s.setDelFlag("0");
        sessionMapper.insert(s);
        return s;
    }

    public List<AiSession> listByUser(Long userId)
    {
        return listByUser(userId, false);
    }

    public List<AiSession> listForOverview(Long userId)
    {
        return listByUser(userId, true);
    }

    private List<AiSession> listByUser(Long userId, boolean includeDeleted)
    {
        return sessionMapper.selectList(new LambdaQueryWrapper<AiSession>()
                .eq(AiSession::getUserId, userId)
                .eq(!includeDeleted, AiSession::getDelFlag, "0")
                .orderByDesc(AiSession::getUpdateTime));
    }

    public AiSession getById(Long id)
    {
        return sessionMapper.selectById(id);
    }

    public void increaseMessageCount(Long sessionId, int delta)
    {
        sessionMapper.update(null, new LambdaUpdateWrapper<AiSession>()
                .eq(AiSession::getId, sessionId)
                .eq(AiSession::getDelFlag, "0")
                .setSql("message_count = COALESCE(message_count, 0) + {0}", delta)
                .setSql("update_time = NOW()"));
    }

    /** 生成摘要时不持有数据库锁，防止延迟结束的旧请求覆盖已经推进的摘要。 */
    void updateSummary(AiSession session, String summary)
    {
        String previous = session.getContextSummary();
        sessionMapper.update(null, new LambdaUpdateWrapper<AiSession>()
                .eq(AiSession::getId, session.getId())
                .eq(AiSession::getUserId, session.getUserId())
                .eq(AiSession::getDelFlag, "0")
                .isNull(previous == null, AiSession::getContextSummary)
                .eq(previous != null, AiSession::getContextSummary, previous)
                .set(AiSession::getContextSummary, summary));
    }

    /**
     * 修改会话名称（校验归属；与 create 一致截断 20 字）
     */
    public void rename(Long userId, Long sessionId, String name)
    {
        AiSession s = getOwned(userId, sessionId);
        String trimmed = name == null ? "" : name.trim();
        if (trimmed.isEmpty())
        {
            throw new ServiceException("会话名称不能为空");
        }
        if (trimmed.length() > 20)
        {
            throw new ServiceException("会话名称不能超过20个字符");
        }
        sessionMapper.update(null, new LambdaUpdateWrapper<AiSession>()
                .eq(AiSession::getId, s.getId())
                .eq(AiSession::getDelFlag, "0")
                .set(AiSession::getSessionName, trimmed)
                .setSql("update_time = NOW()"));
    }

    /** 在持有会话行锁的删除事务中更新持有者的可见状态。 */
    void hideFromOwner(AiSession session)
    {
        sessionMapper.update(null, new LambdaUpdateWrapper<AiSession>()
                .eq(AiSession::getId, session.getId())
                .eq(AiSession::getUserId, session.getUserId())
                .set(AiSession::getDelFlag, "2"));
    }

    /** 取本人未删除的会话，不存在/无权限统一抛"会话不存在" */
    public AiSession getOwned(Long userId, Long sessionId)
    {
        AiSession s = sessionMapper.selectById(sessionId);
        return assertOwned(userId, s);
    }

    /** 在创建/删除待确认操作的事务中锁定会话行，消除删除与预览之间的竞态。 */
    public AiSession getOwnedForUpdate(Long userId, Long sessionId)
    {
        AiSession s = sessionMapper.selectOne(new LambdaQueryWrapper<AiSession>()
                .eq(AiSession::getId, sessionId)
                .last("FOR UPDATE"));
        return assertOwned(userId, s);
    }

    private AiSession assertOwned(Long userId, AiSession s)
    {
        if (s == null || !userId.equals(s.getUserId()) || "2".equals(s.getDelFlag()))
        {
            throw new ServiceException("会话不存在");
        }
        return s;
    }

    public long countForOverview(Long userId)
    {
        return sessionMapper.selectCount(new LambdaQueryWrapper<AiSession>()
                .eq(AiSession::getUserId, userId));
    }
}
