package com.lxq.cloud.module.ai.service;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lxq.cloud.module.ai.entity.AiSkill;
import com.lxq.cloud.module.ai.mapper.AiSkillMapper;
import com.lxq.cloud.module.ai.vo.AiHotWordVo;
import com.lxq.common.redis.service.RedisService;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * AI 技能（Skill）服务：问题关键词命中技能时把偏好注入提示词；
 * 异步累计热词词频（Redis zset，30 天），支撑"技能进化"与热词统计。
 *
 * @author lxq
 */
@Service
@RequiredArgsConstructor
public class AiSkillService
{
    private static final Logger log = LoggerFactory.getLogger(AiSkillService.class);

    private static final String HOT_WORD_KEY = "ai:hotwords";

    /** 热词停用词（2-gram 无意义组合） */
    private static final Set<String> STOP_WORDS = Set.of(
            "一下", "哪些", "哪个", "怎么", "怎样", "什么", "介绍", "请问", "帮我", "帮忙",
            "看看", "查看", "告诉", "当前", "现在", "这个", "那个", "我们", "你们", "他们",
            "可以", "如果", "是否", "有没有", "如何", "为什么", "多少", "几个");

    private final AiSkillMapper mapper;
    private final RedisService redisService;

    /** 全局启用技能列表 */
    public List<AiSkill> enabledGlobals()
    {
        return mapper.selectList(new LambdaQueryWrapper<AiSkill>()
                .eq(AiSkill::getType, "GLOBAL")
                .eq(AiSkill::getStatus, "0")
                .eq(AiSkill::getDelFlag, "0"));
    }

    /**
     * 问题命中技能则返回提示词片段（多个命中拼接），未命中返回 null
     */
    public String matchSkills(String question)
    {
        if (question == null || question.isEmpty())
        {
            return null;
        }
        StringBuilder hint = new StringBuilder();
        for (AiSkill skill : enabledGlobals())
        {
            JSONObject trigger = parseJson(skill.getTriggerConditions());
            if (trigger == null)
            {
                continue;
            }
            boolean hit = false;
            JSONArray keywords = trigger.getJSONArray("keywords");
            if (keywords != null)
            {
                for (int i = 0; i < keywords.size(); i++)
                {
                    if (question.contains(keywords.getString(i)))
                    {
                        hit = true;
                        break;
                    }
                }
            }
            if (hit)
            {
                JSONObject actions = parseJson(skill.getActions());
                String promptHint = actions != null ? actions.getString("promptHint") : null;
                if (promptHint != null)
                {
                    hint.append("- ").append(skill.getName()).append(": ").append(promptHint).append('\n');
                }
                skill.setHitCount((skill.getHitCount() == null ? 0 : skill.getHitCount()) + 1);
                mapper.updateById(skill);
            }
        }
        return hint.length() == 0 ? null : hint.toString();
    }

    /** 异步累计热词（非重叠 2-gram 中文关键词抽取 + 停用词过滤） */
    @Async
    public void evolveAsync(Long userId, String question)
    {
        try
        {
            if (question == null)
            {
                return;
            }
            String cleaned = question.replaceAll("[\\p{Punct}\\s0-9a-zA-Z]", "");
            for (int i = 0; i + 2 <= cleaned.length(); i += 2)
            {
                String gram = cleaned.substring(i, i + 2);
                if (STOP_WORDS.contains(gram))
                {
                    continue;
                }
                redisService.redisTemplate.opsForZSet().incrementScore(HOT_WORD_KEY, gram, 1);
            }
            redisService.expire(HOT_WORD_KEY, 30, TimeUnit.DAYS);
        }
        catch (Exception e)
        {
            log.warn("[AI-Skill] 热词累计失败: {}", e.getMessage());
        }
    }

    /** 热词 TopN（带词频权重，供词云按权重渲染大小） */
    public List<AiHotWordVo> hotWordsWithScore(int topN)
    {
        List<AiHotWordVo> result = new ArrayList<>();
        Set<ZSetOperations.TypedTuple<Object>> tuples = redisService.redisTemplate.opsForZSet()
                .reverseRangeWithScores(HOT_WORD_KEY, 0, topN - 1L);
        if (tuples == null)
        {
            return result;
        }
        for (ZSetOperations.TypedTuple<Object> tuple : tuples)
        {
            if (tuple.getValue() == null)
            {
                continue;
            }
            AiHotWordVo vo = new AiHotWordVo();
            vo.setWord(String.valueOf(tuple.getValue()));
            vo.setWeight(tuple.getScore() == null ? 0L : tuple.getScore().longValue());
            result.add(vo);
        }
        return result;
    }

    public Page<AiSkill> page(int pageNum, int pageSize)
    {
        return mapper.selectPage(new Page<>(pageNum, pageSize),
                new LambdaQueryWrapper<AiSkill>().eq(AiSkill::getDelFlag, "0").orderByDesc(AiSkill::getId));
    }

    public AiSkill getById(Long id)
    {
        return mapper.selectById(id);
    }

    public void add(AiSkill entity)
    {
        entity.setDelFlag("0");
        mapper.insert(entity);
    }

    public void update(AiSkill entity)
    {
        mapper.updateById(entity);
    }

    public void updateStatus(Long id, String status)
    {
        AiSkill s = mapper.selectById(id);
        if (s != null)
        {
            s.setStatus(status);
            mapper.updateById(s);
        }
    }

    public void delete(Long id)
    {
        mapper.deleteById(id);
    }

    private JSONObject parseJson(String text)
    {
        try
        {
            return JSON.parseObject(text);
        }
        catch (Exception e)
        {
            return null;
        }
    }
}
