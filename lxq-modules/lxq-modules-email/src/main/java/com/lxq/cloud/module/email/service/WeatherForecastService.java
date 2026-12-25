package com.lxq.cloud.module.email.service;

import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import com.lxq.cloud.module.email.utils.WeatherUtil;
import com.lxq.cloud.module.email.vo.TomorrowWeatherVO;
import com.lxq.common.core.exception.ServiceException;
import com.lxq.common.redis.service.RedisService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.concurrent.TimeUnit;

/**
 * 明天的天气。同一城市的结果缓存半小时，避免每次打开页面都请求天气服务。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WeatherForecastService {

    private static final ZoneId CHINA = ZoneId.of("Asia/Shanghai");
    private static final long CACHE_MINUTES = 30;

    private final WeatherUtil weatherUtil;
    private final RedisService redisService;

    public TomorrowWeatherVO tomorrow(String province, String city) {
        LocalDate date = LocalDate.now(CHINA).plusDays(1);
        String key = "weather:tomorrow:" + date + ":" + province + ":" + city;
        String cached = redisService.getCacheObject(key);
        try {
            JSONObject day;
            if (cached == null) {
                day = fetch(province, city, date);
                redisService.setCacheObject(key, day.toString(), CACHE_MINUTES, TimeUnit.MINUTES);
            } else {
                day = new JSONObject(cached);
            }
            return new TomorrowWeatherVO(province, city, date, describe(day.getStr("textDay"), day.getStr("textNight")),
                    day.getStr("iconDay"), Integer.parseInt(day.getStr("tempMax")), Integer.parseInt(day.getStr("tempMin")));
        } catch (RuntimeException e) {
            // 具体原因可能包含服务地址或配置情况，只写日志
            log.warn("查询明天天气失败: {} {}", province, city, e);
            throw new ServiceException("暂时查不到" + city + "明天的天气，请稍后再试");
        }
    }

    private JSONObject fetch(String province, String city, LocalDate date) {
        JSONArray locations = weatherUtil.selectCityCode(city, province).getJSONArray("location");
        if (locations == null || locations.isEmpty()) {
            throw new IllegalStateException("天气服务没有找到该城市");
        }
        JSONObject forecast = weatherUtil.getDailyForecast(locations.getJSONObject(0).getStr("id"));
        if (!"200".equals(forecast.getStr("code"))) {
            throw new IllegalStateException("天气服务返回 " + forecast.getStr("code"));
        }
        for (JSONObject day : forecast.getJSONArray("daily").jsonIter()) {
            if (date.toString().equals(day.getStr("fxDate"))) {
                return day;
            }
        }
        throw new IllegalStateException("天气预报里没有 " + date);
    }

    private static String describe(String day, String night) {
        return night == null || night.isBlank() || night.equals(day) ? day : day + "转" + night;
    }
}
