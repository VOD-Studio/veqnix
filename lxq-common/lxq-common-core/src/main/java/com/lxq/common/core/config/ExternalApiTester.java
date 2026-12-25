package com.lxq.common.core.config;

import java.util.Map;

/**
 * 供「模型配置」测试系统内置非 OpenAI 协议外部接口（如和风天气 EdDSA）的扩展钩子。
 */
public interface ExternalApiTester
{
    /**
     * 使用给定凭据测试和风天气实况查询，成功返回摘要（包含 reply / location 等），失败抛出 ServiceException。
     */
    Map<String, Object> testQWeather(String host, String privateKeyPem, String kid, String sub);
}
