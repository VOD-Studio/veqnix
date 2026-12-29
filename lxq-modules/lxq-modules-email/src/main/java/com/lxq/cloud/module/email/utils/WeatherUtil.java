package com.lxq.cloud.module.email.utils;

import cn.hutool.core.util.StrUtil;
import cn.hutool.http.HttpRequest;
import cn.hutool.http.HttpResponse;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.lxq.common.core.config.ExternalApiConfigProvider;
import com.lxq.common.core.config.SiteIntegrationConfigProvider;
import com.lxq.common.core.config.SiteIntegrationKeys;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 和风天气工具类（API 鉴权 JWT 由 {@link JWTUtil} 生成）
 *
 * @author lxq
 */
@Component
@Slf4j
public class WeatherUtil {

    @Resource
    private JWTUtil jwtUtil;

    @Autowired(required = false)
    private SiteIntegrationConfigProvider integrationConfig;

    @Autowired(required = false)
    private ExternalApiConfigProvider apiConfig;

    @Value("${weather.hf.host:}")
    private String host;
    @Value("${weather.hf.selectCityCodeUrl:/geo/v2/city/lookup}")
    private String selectCityCodeUrl;
    @Value("${weather.hf.realWeatherUrl:/v7/weather/now}")
    private String realWeatherUrl;
    @Value("${weather.hf.dailyForecastUrl:/v7/weather/3d}")
    private String dailyForecastUrl;

    private String resolveHost() {
        if (integrationConfig != null
                && !integrationConfig.getBoolean(SiteIntegrationKeys.FEATURE_WEATHER_ENABLED, true)) {
            throw new IllegalStateException("和风天气功能已在「系统管理 → 站点与集成配置」中关闭");
        }
        ExternalApiConfigProvider.ApiSpec modelSpec = apiConfig == null
                ? null
                : apiConfig.byBuiltinCode(ExternalApiConfigProvider.BUILTIN_QWEATHER).orElse(null);
        if (modelSpec != null && !modelSpec.enabled()) {
            throw new IllegalStateException("和风天气服务已在「门户管理 → 模型配置」中停用");
        }
        String effective = "";
        if (modelSpec != null && StrUtil.isNotBlank(modelSpec.baseUrl())) {
            effective = modelSpec.baseUrl();
        } else if (integrationConfig != null) {
            effective = integrationConfig.getOrDefault(SiteIntegrationKeys.WEATHER_HF_HOST, host);
        } else {
            effective = host;
        }
        if (StrUtil.isBlank(effective)) {
            throw new IllegalStateException("和风天气 API Host 未配置，请在「门户管理 → 模型配置」或环境变量设置 WEATHER_HF_HOST");
        }
        return effective.trim().replaceAll("/+$", "");
    }

    /** 使用显式凭据测试和风天气实况（供模型配置页未保存表单直接测试连接，不受功能开关阻断）。 */
    public JSONObject testRealWeatherWithCredentials(String customHost, String privateKeyPem, String kid, String sub,
                                                     String province, String city) throws Exception {
        String cleanHost = customHost.trim().replaceAll("/+$", "");
        String token = jwtUtil.buildJwt(privateKeyPem, kid, sub);
        String lookupUrl = StrUtil.format("{}?location={}&adm={}", cleanHost + selectCityCodeUrl, city, province);
        HttpResponse lookupResp = HttpRequest.get(lookupUrl)
                .header("Authorization", "Bearer " + token)
                .timeout(12000)
                .execute();
        if (!lookupResp.isOk()) {
            throw new RuntimeException("城市查询失败，HTTP " + lookupResp.getStatus());
        }
        JSONObject lookupJson = JSONUtil.parseObj(lookupResp.body());
        var locations = lookupJson.getJSONArray("location");
        if (locations == null || locations.isEmpty()) {
            throw new RuntimeException("未查询到城市 " + province + " " + city);
        }
        JSONObject loc = locations.getJSONObject(0);
        String nowUrl = StrUtil.format("{}?location={}", cleanHost + realWeatherUrl, loc.getStr("id"));
        HttpResponse nowResp = HttpRequest.get(nowUrl)
                .header("Authorization", "Bearer " + token)
                .timeout(12000)
                .execute();
        if (!nowResp.isOk()) {
            throw new RuntimeException("实况天气查询失败，HTTP " + nowResp.getStatus());
        }
        JSONObject nowJson = JSONUtil.parseObj(nowResp.body());
        nowJson.set("_locationName", loc.getStr("adm1", province) + " · " + loc.getStr("name", city));
        return nowJson;
    }

    /**
     * 获取实时天气信息
     * @param cityCode 城市代码（不能为空）
     * @return 天气信息
     * @throws IllegalArgumentException 如果参数为空
     * @throws RuntimeException 如果API请求失败
     */
    public JSONObject getRealWeather(String cityCode) throws RuntimeException {
        return requestWeather(realWeatherUrl, cityCode);
    }

    /**
     * 获取今天起三天的每日预报，daily 数组每项一天
     * @param cityCode 城市代码（不能为空）
     */
    public JSONObject getDailyForecast(String cityCode) {
        return requestWeather(dailyForecastUrl, cityCode);
    }

    private JSONObject requestWeather(String path, String cityCode) {
        // 1. 参数校验
        if (StrUtil.isBlank(cityCode)) {
            throw new IllegalArgumentException("城市代码不能为空");
        }
        String effectiveHost = resolveHost();

        try {
            // 2. 安全构建URL（Hutool自动处理URL编码）
            String url = StrUtil.format("{}?location={}",
                    effectiveHost + path,
                    cityCode
            );

            // 3. 创建带JWT认证头的GET请求
            HttpResponse response = HttpRequest.get(url)
                    // 添加JWT头
                    .header("Authorization", "Bearer " + jwtUtil.getJwt())
                    .execute();

            // 4. 检查HTTP状态码
            if (!response.isOk()) {
                throw new RuntimeException("API请求失败，状态码: " + response.getStatus());
            }
            String responseBody = response.body();
            JSONObject jsonResponse = JSONUtil.parseObj(responseBody);
            if (!jsonResponse.containsKey("code")) {
                throw new RuntimeException("响应中未找到城市代码");
            }
            return jsonResponse;
        } catch (Exception e) {
            throw new RuntimeException("请求天气失败: " + e.getMessage(), e);
        }
    }

    /**
     * 查询城市代码
     * @param cityName 城市名（不能为空）
     * @param province 省份名（不能为空）
     * @return 城市代码
     * @throws IllegalArgumentException 如果参数为空
     * @throws RuntimeException 如果API请求失败
     */
    public JSONObject selectCityCode(String cityName, String province) throws RuntimeException {
        // 1. 参数校验
        if (StrUtil.isBlank(cityName) || StrUtil.isBlank(province)) {
            throw new IllegalArgumentException("城市名和省份名不能为空");
        }
        String effectiveHost = resolveHost();

        try {
            // 2. 安全构建URL（Hutool自动处理URL编码）
            String url = StrUtil.format("{}?location={}&adm={}",
                    effectiveHost + selectCityCodeUrl,
                    cityName.contains("·") ? StrUtil.subAfter(cityName, "·", false) : cityName,
                    cityName.contains("·") ? StrUtil.subBefore(cityName, "·", false) : province
            );

            // 3. 创建带JWT认证头的GET请求
            HttpResponse response = HttpRequest.get(url)
                    // 添加JWT头
                    .header("Authorization", "Bearer " + jwtUtil.getJwt())
                    .execute();

            // 4. 检查HTTP状态码
            if (!response.isOk()) {
                throw new RuntimeException("API请求失败，状态码: " + response.getStatus());
            }

            // 5. 解析响应
            String responseBody = response.body();
            JSONObject jsonResponse = JSONUtil.parseObj(responseBody);
            if (!jsonResponse.containsKey("code")) {
                throw new RuntimeException("响应中未找到城市代码");
            }

            return jsonResponse;
        } catch (Exception e) {
            throw new RuntimeException("请求城市代码失败: " + e.getMessage(), e);
        }
    }
}
