package com.lxq.cloud.module.email.utils;

import cn.hutool.core.util.StrUtil;
import cn.hutool.http.HttpRequest;
import cn.hutool.http.HttpResponse;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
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

    @Value("${weather.hf.host:}")
    private String host;
    @Value("${weather.hf.selectCityCodeUrl:/geo/v2/city/lookup}")
    private String selectCityCodeUrl;
    @Value("${weather.hf.realWeatherUrl:/v7/weather/now}")
    private String realWeatherUrl;
    @Value("${weather.hf.dailyForecastUrl:/v7/weather/3d}")
    private String dailyForecastUrl;

    private String resolveHost() {
        String effective = integrationConfig == null
                ? host
                : integrationConfig.getOrDefault(SiteIntegrationKeys.WEATHER_HF_HOST, host);
        if (StrUtil.isBlank(effective)) {
            throw new IllegalStateException("和风天气 API Host 未配置，请在「系统管理 → 站点与集成配置」或环境变量设置 WEATHER_HF_HOST");
        }
        return effective.trim().replaceAll("/+$", "");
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
                    cityName,
                    province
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
