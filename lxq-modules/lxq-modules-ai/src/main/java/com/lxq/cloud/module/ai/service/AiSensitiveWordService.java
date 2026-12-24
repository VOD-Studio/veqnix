package com.lxq.cloud.module.ai.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lxq.cloud.module.ai.entity.AiSensitiveWord;
import com.lxq.cloud.module.ai.mapper.AiSensitiveWordMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.stream.Collectors;

/**
 * AI 敏感词服务
 *
 * @author lxq
 */
@Service
@RequiredArgsConstructor
public class AiSensitiveWordService
{
    private final AiSensitiveWordMapper mapper;

    public List<String> enabledWords()
    {
        return mapper.selectList(new LambdaQueryWrapper<AiSensitiveWord>()
                .eq(AiSensitiveWord::getStatus, "0")
                .eq(AiSensitiveWord::getDelFlag, "0"))
                .stream().map(AiSensitiveWord::getWord).collect(Collectors.toList());
    }

    /** 敏感词缓存（60s 刷新）：流式逐片检测/问题拦截用，避免每个 chunk 都查库；
     *  管理端新增词最多 60s 后生效 */
    private volatile List<String> cachedWords = List.of();
    private volatile long cachedAt = 0L;

    public List<String> enabledWordsCached()
    {
        long now = System.currentTimeMillis();
        if (now - cachedAt > 60_000L)
        {
            cachedWords = enabledWords();
            cachedAt = now;
        }
        return cachedWords;
    }

    /** 命中敏感词则返回该词，未命中返回 null */
    public String match(String text)
    {
        if (text == null || text.isEmpty())
        {
            return null;
        }
        for (String word : enabledWordsCached())
        {
            if (!word.isEmpty() && text.contains(word))
            {
                return word;
            }
        }
        return null;
    }

    /** 缓存词表的最大词长（流式滚动检测窗口大小用） */
    public int maxWordLength()
    {
        return enabledWordsCached().stream().mapToInt(String::length).max().orElse(0);
    }

    /** 命中敏感词则替换为 ***，返回处理后的文本 */
    public String filter(String text)
    {
        if (text == null)
        {
            return null;
        }
        for (String word : enabledWords())
        {
            text = text.replace(word, "***");
        }
        return text;
    }

    public Page<AiSensitiveWord> page(int pageNum, int pageSize, String word)
    {
        return mapper.selectPage(new Page<>(pageNum, pageSize),
                new LambdaQueryWrapper<AiSensitiveWord>()
                        .like(word != null && !word.isEmpty(), AiSensitiveWord::getWord, word)
                        .eq(AiSensitiveWord::getDelFlag, "0")
                        .orderByDesc(AiSensitiveWord::getId));
    }

    public void add(AiSensitiveWord entity)
    {
        entity.setDelFlag("0");
        mapper.insert(entity);
    }

    public void update(AiSensitiveWord entity)
    {
        mapper.updateById(entity);
    }

    public void delete(Long id)
    {
        mapper.deleteById(id);
    }
}
