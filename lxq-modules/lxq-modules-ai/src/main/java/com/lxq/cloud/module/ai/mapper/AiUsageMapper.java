package com.lxq.cloud.module.ai.mapper;

import org.apache.ibatis.annotations.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

@Mapper
public interface AiUsageMapper
{
    record Entry(LocalDate day, String provider, String model, long calls, long input, long output,
                 long cached, long tokens, BigDecimal cost) {}
    record Limits(BigDecimal lowCny, BigDecimal budgetCny, BigDecimal budgetUsd) {}

    @Insert("""
        INSERT INTO ai_model_usage_daily(usage_day,provider,model_code,calls,input_tokens,output_tokens,
            cached_tokens,total_tokens,estimated_cost)
        VALUES(#{day},#{provider},#{model},#{calls},#{input},#{output},#{cached},#{tokens},#{cost})
        ON DUPLICATE KEY UPDATE calls=calls+1, input_tokens=input_tokens+VALUES(input_tokens),
            output_tokens=output_tokens+VALUES(output_tokens), cached_tokens=cached_tokens+VALUES(cached_tokens),
            total_tokens=total_tokens+VALUES(total_tokens), estimated_cost=estimated_cost+VALUES(estimated_cost)
        """)
    void add(Entry entry);

    @Select("""
        SELECT usage_day,provider,model_code,calls,input_tokens,output_tokens,cached_tokens,total_tokens,estimated_cost
        FROM ai_model_usage_daily ORDER BY usage_day DESC,provider,model_code
        """)
    List<Entry> daily();

    @Select("SELECT low_cny,budget_cny,budget_usd FROM ai_usage_settings WHERE id=1")
    Limits limits();

    @Select("SELECT DATE_FORMAT(since_time,'%Y-%m-%d %H:%i') FROM ai_usage_settings WHERE id=1")
    String since();

    @Update("UPDATE ai_usage_settings SET low_cny=#{lowCny},budget_cny=#{budgetCny},budget_usd=#{budgetUsd} WHERE id=1")
    void save(Limits limits);

    @Update("UPDATE ai_usage_settings SET notified_on=CURRENT_DATE WHERE id=1 AND (notified_on IS NULL OR notified_on<CURRENT_DATE)")
    int claimAlert();

    @Update("UPDATE ai_usage_settings SET notified_on=NULL WHERE id=1 AND notified_on=CURRENT_DATE")
    void releaseAlert();
}
