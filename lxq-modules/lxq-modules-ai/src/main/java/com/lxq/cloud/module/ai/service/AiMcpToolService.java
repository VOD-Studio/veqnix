package com.lxq.cloud.module.ai.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lxq.cloud.module.ai.entity.AiMcpTool;
import com.lxq.cloud.module.ai.mapper.AiMcpToolMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * AI MCP 工具配置服务
 *
 * @author lxq
 */
@Service
@RequiredArgsConstructor
public class AiMcpToolService
{
    private final AiMcpToolMapper mapper;

    public List<AiMcpTool> listEnabled()
    {
        return mapper.selectList(new LambdaQueryWrapper<AiMcpTool>()
                .eq(AiMcpTool::getStatus, "0")
                .eq(AiMcpTool::getDelFlag, "0"));
    }

    /** 在给定工具名中，被后台登记为禁用或已删除的（未登记的视为启用） */
    public Set<String> disabledAmong(Collection<String> toolNames)
    {
        if (toolNames == null || toolNames.isEmpty())
        {
            return Set.of();
        }
        return mapper.selectList(new LambdaQueryWrapper<AiMcpTool>()
                        .in(AiMcpTool::getToolName, toolNames)
                        .and(w -> w.ne(AiMcpTool::getStatus, "0").or().ne(AiMcpTool::getDelFlag, "0")))
                .stream().map(AiMcpTool::getToolName).collect(Collectors.toSet());
    }

    public Page<AiMcpTool> page(int pageNum, int pageSize)
    {
        return mapper.selectPage(new Page<>(pageNum, pageSize),
                new LambdaQueryWrapper<AiMcpTool>()
                        .eq(AiMcpTool::getDelFlag, "0")
                        .orderByDesc(AiMcpTool::getId));
    }

    public AiMcpTool getById(Long id)
    {
        return mapper.selectById(id);
    }

    public void add(AiMcpTool entity)
    {
        entity.setDelFlag("0");
        mapper.insert(entity);
    }

    public void update(AiMcpTool entity)
    {
        mapper.updateById(entity);
    }

    public void updateStatus(Long id, String status)
    {
        AiMcpTool t = mapper.selectById(id);
        if (t != null)
        {
            t.setStatus(status);
            mapper.updateById(t);
        }
    }

    public void delete(Long id)
    {
        mapper.deleteById(id);
    }
}
