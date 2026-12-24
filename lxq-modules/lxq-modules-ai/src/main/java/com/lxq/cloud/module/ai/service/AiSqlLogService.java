package com.lxq.cloud.module.ai.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lxq.cloud.module.ai.entity.AiSqlLog;
import com.lxq.cloud.module.ai.mapper.AiSqlLogMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * NL2SQL 审计日志服务
 *
 * @author lxq
 */
@Service
@RequiredArgsConstructor
public class AiSqlLogService
{
    private final AiSqlLogMapper mapper;

    public Page<AiSqlLog> page(int pageNum, int pageSize, Long userId, String db)
    {
        return mapper.selectPage(new Page<>(pageNum, pageSize),
                new LambdaQueryWrapper<AiSqlLog>()
                        .eq(userId != null, AiSqlLog::getUserId, userId)
                        .eq(db != null && !db.isEmpty(), AiSqlLog::getTargetDb, db)
                        .orderByDesc(AiSqlLog::getId));
    }

    public AiSqlLog getById(Long id)
    {
        return mapper.selectById(id);
    }
}
