package com.lxq.system.mapper;

import com.lxq.system.domain.SysIntegrationConfig;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Result;
import org.apache.ibatis.annotations.Results;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 站点与外部集成动态配置 Mapper（平台数据源组）。
 */
public interface SysIntegrationConfigMapper
{
    @Select("SELECT config_key, group_code, config_value, is_secret, update_by, update_time FROM sys_integration_config")
    @Results({
            @Result(column = "config_key", property = "configKey", id = true),
            @Result(column = "group_code", property = "groupCode"),
            @Result(column = "config_value", property = "configValue"),
            @Result(column = "is_secret", property = "isSecret"),
            @Result(column = "update_by", property = "updateBy"),
            @Result(column = "update_time", property = "updateTime")
    })
    List<SysIntegrationConfig> selectAll();

    @Insert("INSERT INTO sys_integration_config (config_key, group_code, config_value, is_secret, update_by, update_time) " +
            "VALUES (#{configKey}, #{groupCode}, #{configValue}, #{isSecret}, #{updateBy}, NOW(3)) " +
            "ON DUPLICATE KEY UPDATE group_code = VALUES(group_code), config_value = VALUES(config_value), " +
            "is_secret = VALUES(is_secret), update_by = VALUES(update_by), update_time = NOW(3)")
    int upsert(SysIntegrationConfig item);

    @Delete("DELETE FROM sys_integration_config WHERE config_key = #{configKey}")
    int deleteByKey(@Param("configKey") String configKey);
}
