package com.lxq.cloud.module.ai.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.lxq.cloud.module.ai.entity.AiMessage;
import com.lxq.cloud.module.ai.entity.AiSession;
import com.lxq.cloud.module.ai.entity.AiUserStat;
import com.lxq.cloud.module.ai.mapper.AiMessageMapper;
import com.lxq.cloud.module.ai.mapper.AiSessionMapper;
import com.lxq.cloud.module.ai.mapper.AiUserStatMapper;
import com.lxq.cloud.module.ai.vo.AiUserOverviewVo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * AI 用户统计服务。
 * 用户总览以平台库（lxq-cloud.sys_user）为唯一用户源，本地仅提供调用统计——
 * 平台所有用户都可见（未使用过 AI 的用户统计为 0）。
 *
 * @author lxq
 */
@Service
public class AiUserStatService
{
    private static final Logger log = LoggerFactory.getLogger(AiUserStatService.class);

    private final AiUserStatMapper mapper;
    private final AiSessionService sessionService;
    private final AiSessionMapper sessionMapper;
    private final AiMessageMapper messageMapper;
    private final Map<String, ? extends DataSource> businessDataSources;

    public AiUserStatService(AiUserStatMapper mapper, AiSessionService sessionService,
                             AiSessionMapper sessionMapper, AiMessageMapper messageMapper,
                             @Qualifier("aiBusinessDataSources") Map<String, ? extends DataSource> businessDataSources)
    {
        this.mapper = mapper;
        this.sessionService = sessionService;
        this.sessionMapper = sessionMapper;
        this.messageMapper = messageMapper;
        this.businessDataSources = businessDataSources;
    }

    /** 记录一次调用（不存在则新建） */
    public void recordCall(Long userId, int tokens)
    {
        AiUserStat stat = mapper.selectOne(new LambdaQueryWrapper<AiUserStat>().eq(AiUserStat::getUserId, userId));
        if (stat == null)
        {
            stat = new AiUserStat();
            stat.setUserId(userId);
            stat.setTotalTokens((long) tokens);
            stat.setCallCount(1L);
            stat.setLastActiveTime(new Date());
            stat.setStatus("0");
            stat.setDelFlag("0");
            mapper.insert(stat);
            return;
        }
        stat.setTotalTokens((stat.getTotalTokens() == null ? 0 : stat.getTotalTokens()) + tokens);
        stat.setCallCount((stat.getCallCount() == null ? 0 : stat.getCallCount()) + 1);
        stat.setLastActiveTime(new Date());
        mapper.updateById(stat);
    }

    /**
     * 当前用户最近 7 天（含今日）逐日对话统计：新会话数 / 提问数 / 回答数 / token 消耗。
     * 供普通用户“AI 对话七日详情”类问题使用，数据仅来自本人记录。
     */
    public List<Map<String, Object>> sevenDayDetail(Long userId)
    {
        SimpleDateFormat dayKey = new SimpleDateFormat("yyyy-MM-dd");
        Calendar day = Calendar.getInstance();
        day.set(Calendar.HOUR_OF_DAY, 0);
        day.set(Calendar.MINUTE, 0);
        day.set(Calendar.SECOND, 0);
        day.set(Calendar.MILLISECOND, 0);
        day.add(Calendar.DAY_OF_MONTH, -6);
        Date start = day.getTime();

        // 槽位顺序：新会话 / 提问 / 回答 / tokens
        Map<String, long[]> byDay = new LinkedHashMap<>();
        for (int i = 0; i < 7; i++)
        {
            byDay.put(dayKey.format(day.getTime()), new long[4]);
            day.add(Calendar.DAY_OF_MONTH, 1);
        }

        List<AiSession> sessions = sessionMapper.selectList(new LambdaQueryWrapper<AiSession>()
                .eq(AiSession::getUserId, userId).ge(AiSession::getCreateTime, start));
        for (AiSession session : sessions)
        {
            long[] slot = byDay.get(dayKey.format(session.getCreateTime()));
            if (slot != null)
            {
                slot[0]++;
            }
        }

        List<AiMessage> messages = messageMapper.selectList(new LambdaQueryWrapper<AiMessage>()
                .eq(AiMessage::getUserId, userId).ge(AiMessage::getCreateTime, start));
        for (AiMessage message : messages)
        {
            long[] slot = byDay.get(dayKey.format(message.getCreateTime()));
            if (slot == null)
            {
                continue;
            }
            if ("user".equals(message.getRole()))
            {
                slot[1]++;
            }
            else
            {
                slot[2]++;
            }
            slot[3] += message.getTokenUsage() == null ? 0 : message.getTokenUsage();
        }

        List<Map<String, Object>> result = new ArrayList<>();
        for (Map.Entry<String, long[]> entry : byDay.entrySet())
        {
            long[] value = entry.getValue();
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("date", entry.getKey());
            row.put("newSessions", value[0]);
            row.put("questions", value[1]);
            row.put("answers", value[2]);
            row.put("tokens", value[3]);
            result.add(row);
        }
        return result;
    }

    /**
     * 用户总览分页：平台全量用户（支持 userName 模糊：登录名/昵称），叠加本地 AI 统计
     */
    public List<AiUserOverviewVo> overviewList(String userName, int pageNum, int pageSize)
    {
        Map<Long, AiUserOverviewVo> stats = loadStatMap();
        List<AiUserOverviewVo> result = new ArrayList<>();
        DataSource ds = businessDataSources.get("platform");
        if (ds == null)
        {
            log.warn("[AI-Overview] 未注册 platform 数据源，退化为仅统计用户");
            result.addAll(stats.values());
            return pageOf(result, pageNum, pageSize);
        }
        StringBuilder sql = new StringBuilder(
                "SELECT user_id, user_name, nick_name, avatar FROM sys_user WHERE del_flag = '0'");
        List<Object> params = new ArrayList<>();
        if (userName != null && !userName.isBlank())
        {
            sql.append(" AND (user_name LIKE ? OR nick_name LIKE ?)");
            String like = "%" + userName + "%";
            params.add(like);
            params.add(like);
        }
        sql.append(" ORDER BY user_id");
        try (Connection conn = ds.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql.toString()))
        {
            for (int i = 0; i < params.size(); i++)
            {
                ps.setObject(i + 1, params.get(i));
            }
            int idx = 0;
            try (ResultSet rs = ps.executeQuery())
            {
            while (rs.next() && idx < 500)
            {
                idx++;
                AiUserOverviewVo vo = new AiUserOverviewVo();
                vo.setUserId(rs.getLong(1));
                vo.setUserName(rs.getString(2));
                vo.setNickName(rs.getString(3));
                vo.setAvatar(rs.getString(4));
                AiUserOverviewVo s = stats.get(vo.getUserId());
                if (s != null)
                {
                    vo.setSessionCount(s.getSessionCount());
                    vo.setCallCount(s.getCallCount());
                    vo.setTotalTokens(s.getTotalTokens());
                    vo.setLastActiveTime(s.getLastActiveTime());
                }
                else
                {
                    vo.setSessionCount(0L);
                    vo.setCallCount(0L);
                    vo.setTotalTokens(0L);
                }
                result.add(vo);
            }
            }
        }
        catch (Exception e)
        {
            log.error("[AI-Overview] 读平台用户失败: {}", e.getMessage());
            result.addAll(stats.values());
        }
        // 有调用记录的排前面
        result.sort((a, b) -> Long.compare(b.getTotalTokens() == null ? 0 : b.getTotalTokens(),
                a.getTotalTokens() == null ? 0 : a.getTotalTokens()));
        return pageOf(result, pageNum, pageSize);
    }

    public long overviewTotal(String userName)
    {
        DataSource ds = businessDataSources.get("platform");
        if (ds == null)
        {
            return mapper.selectCount(new LambdaQueryWrapper<AiUserStat>().eq(AiUserStat::getDelFlag, "0"));
        }
        StringBuilder sql = new StringBuilder("SELECT COUNT(*) FROM sys_user WHERE del_flag = '0'");
        List<Object> params = new ArrayList<>();
        if (userName != null && !userName.isBlank())
        {
            sql.append(" AND (user_name LIKE ? OR nick_name LIKE ?)");
            String like = "%" + userName + "%";
            params.add(like);
            params.add(like);
        }
        try (Connection conn = ds.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql.toString()))
        {
            for (int i = 0; i < params.size(); i++)
            {
                ps.setObject(i + 1, params.get(i));
            }
            try (ResultSet rs = ps.executeQuery())
            {
                return rs.next() ? rs.getLong(1) : 0;
            }
        }
        catch (Exception e)
        {
            log.error("[AI-Overview] 统计平台用户失败: {}", e.getMessage());
            return 0;
        }
    }

    private Map<Long, AiUserOverviewVo> loadStatMap()
    {
        Map<Long, AiUserOverviewVo> map = new HashMap<>();
        for (AiUserStat stat : mapper.selectList(new LambdaQueryWrapper<AiUserStat>().eq(AiUserStat::getDelFlag, "0")))
        {
            AiUserOverviewVo vo = new AiUserOverviewVo();
            vo.setUserId(stat.getUserId());
            vo.setSessionCount(sessionService.countForOverview(stat.getUserId()));
            vo.setCallCount(stat.getCallCount());
            vo.setTotalTokens(stat.getTotalTokens());
            vo.setLastActiveTime(stat.getLastActiveTime());
            map.put(stat.getUserId(), vo);
        }
        return map;
    }

    private List<AiUserOverviewVo> pageOf(List<AiUserOverviewVo> all, int pageNum, int pageSize)
    {
        int from = Math.max(0, (pageNum - 1) * pageSize);
        int to = Math.min(all.size(), from + pageSize);
        return from >= all.size() ? new ArrayList<>() : new ArrayList<>(all.subList(from, to));
    }
}
