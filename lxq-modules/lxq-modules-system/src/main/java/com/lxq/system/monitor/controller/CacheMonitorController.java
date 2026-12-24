package com.lxq.system.monitor.controller;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.connection.DataType;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import com.lxq.common.core.constant.CacheConstants;
import com.lxq.common.core.web.domain.AjaxResult;
import com.lxq.common.redis.service.RedisService;
import com.lxq.common.security.annotation.RequiresPermissions;

/**
 * 缓存监控（Redis 服务器信息 + key 空间统计 + 缓存列表管理）。
 * 原微服务分支由 emission-admin 提供，拆除超低排时一并移除——2026-09-15 恢复到 system 模块。
 * RedisTemplate 在 system 模块上下文非必需（required=false 防启动失败，不可用时接口返回错误）。
 *
 * @author lxq
 */
@RestController
@RequestMapping("/monitor/cache")
public class CacheMonitorController
{
    @Autowired(required = false)
    @SuppressWarnings("unchecked")
    private RedisTemplate<Object, Object> redisTemplate;

    @Autowired
    private RedisService redisService;

    /** Redis 服务器信息（版本/内存/客户端/持久化状态等） */
    @RequiresPermissions("monitor:cache")
    @GetMapping("/info")
    public AjaxResult getInfo()
    {
        Properties info = readInfo();
        Properties keySpace = new Properties();
        for (String key : info.stringPropertyNames())
        {
            if (key.matches("db[0-9]+"))
            {
                keySpace.setProperty(key, info.getProperty(key));
            }
        }
        return AjaxResult.success(buildCacheInfo(info, keySpace));
    }

    /** 各 db 的 key 数量与平均 TTL */
    @RequiresPermissions("monitor:cache")
    @GetMapping("/keys")
    public AjaxResult getKeysSize()
    {
        return AjaxResult.success(buildKeysSize(readInfo()));
    }

    /** 缓存名称列表（本系统在用的 Redis key 前缀） */
    @RequiresPermissions("monitor:cache:list")
    @GetMapping("/getNames")
    public AjaxResult getNames()
    {
        List<Map<String, String>> caches = new ArrayList<>();
        addCacheName(caches, CacheConstants.LOGIN_TOKEN_KEY, "用户令牌缓存");
        addCacheName(caches, CacheConstants.CAPTCHA_CODE_KEY, "验证码缓存");
        addCacheName(caches, CacheConstants.SYS_CONFIG_KEY, "系统配置缓存");
        addCacheName(caches, CacheConstants.SYS_DICT_KEY, "数据字典缓存");
        addCacheName(caches, CacheConstants.PWD_ERR_CNT_KEY, "密码错误次数缓存");
        addCacheName(caches, CacheConstants.WECHAT_STATE_KEY, "微信 OAuth state 缓存");
        addCacheName(caches, CacheConstants.WECHAT_TICKET_KEY, "微信登录票据缓存");
        addCacheName(caches, CacheConstants.WECHAT_BIND_TICKET_KEY, "微信绑定票据缓存");
        addCacheName(caches, CacheConstants.WECHAT_RATE_LIMIT_KEY, "微信端点限流计数缓存");
        return AjaxResult.success(caches);
    }

    /** 指定缓存名称（key 前缀）下的全部 key */
    @RequiresPermissions("monitor:cache:list")
    @GetMapping("/getKeys/{cacheName}")
    public AjaxResult getKeys(@PathVariable("cacheName") String cacheName)
    {
        List<Map<String, String>> result = new ArrayList<>();
        for (String key : redisService.keys(cacheName + "*"))
        {
            Map<String, String> row = new HashMap<>(2);
            row.put("cacheName", cacheName);
            row.put("cacheKey", key);
            result.add(row);
        }
        return AjaxResult.success(result);
    }

    /** 缓存内容详情（值 + 过期时间；按 key 实际数据类型读取） */
    @RequiresPermissions("monitor:cache:list")
    @GetMapping("/getValue/{cacheName}/{cacheKey}")
    public AjaxResult getValue(@PathVariable("cacheName") String cacheName, @PathVariable("cacheKey") String cacheKey)
    {
        Map<String, Object> result = new HashMap<>(4);
        result.put("cacheName", cacheName);
        result.put("cacheKey", cacheKey);
        result.put("cacheValue", readCacheValue(cacheKey));
        result.put("expire", redisTemplate.getExpire(cacheKey, TimeUnit.SECONDS));
        return AjaxResult.success(result);
    }

    /** 清理指定缓存名称（前缀匹配的全部 key） */
    @RequiresPermissions("monitor:cache:clearCacheName")
    @DeleteMapping("/clearCacheName/{cacheName}")
    public AjaxResult clearCacheName(@PathVariable("cacheName") String cacheName)
    {
        redisService.deleteMatchingKeys(cacheName + "*");
        return AjaxResult.success();
    }

    /** 清理指定单个 key */
    @RequiresPermissions("monitor:cache:clearCacheKey")
    @DeleteMapping("/clearCacheKey/{cacheKey}")
    public AjaxResult clearCacheKey(@PathVariable("cacheKey") String cacheKey)
    {
        redisTemplate.delete(cacheKey);
        return AjaxResult.success();
    }

    /** 清空全部缓存 */
    @RequiresPermissions("monitor:cache:clearAllCache")
    @DeleteMapping("/clearAllCache")
    public AjaxResult clearAllCache()
    {
        redisService.deleteMatchingKeys("*");
        return AjaxResult.success();
    }

    private Properties readInfo()
    {
        return redisTemplate.execute((RedisCallback<Properties>) connection -> connection.serverCommands().info());
    }

    /** 按 key 的实际数据类型读取值（GET 对非 string 类型会抛 WRONGTYPE） */
    private Object readCacheValue(String cacheKey)
    {
        DataType type = redisTemplate.type(cacheKey);
        if (type == DataType.STRING)
        {
            return redisTemplate.opsForValue().get(cacheKey);
        }
        if (type == DataType.HASH)
        {
            return redisTemplate.opsForHash().entries(cacheKey);
        }
        if (type == DataType.LIST)
        {
            return redisTemplate.opsForList().range(cacheKey, 0, -1);
        }
        if (type == DataType.SET)
        {
            return redisTemplate.opsForSet().members(cacheKey);
        }
        if (type == DataType.ZSET)
        {
            return redisTemplate.opsForZSet().rangeWithScores(cacheKey, 0, -1);
        }
        return null;
    }

    private void addCacheName(List<Map<String, String>> caches, String cacheName, String remark)
    {
        Map<String, String> row = new HashMap<>(2);
        row.put("cacheName", cacheName);
        row.put("remark", remark);
        caches.add(row);
    }

    private Map<String, Object> buildCacheInfo(Properties info, Properties keySpace)
    {
        Map<String, Object> result = new HashMap<>();
        result.put("info", info);
        result.put("keySpace", keySpace);
        return result;
    }

    private List<Map<String, Object>> buildKeysSize(Properties info)
    {
        List<Map<String, Object>> result = new ArrayList<>();
        for (String key : info.stringPropertyNames())
        {
            if (key.startsWith("db"))
            {
                Map<String, Object> map = new HashMap<>();
                map.put("cacheName", key);
                map.put("cacheKey", key);
                map.put("cacheValue", info.getProperty(key));
                result.add(map);
            }
        }
        return result;
    }
}
