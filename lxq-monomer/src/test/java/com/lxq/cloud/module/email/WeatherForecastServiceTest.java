package com.lxq.cloud.module.email;

import cn.hutool.json.JSONObject;
import com.lxq.cloud.module.email.service.WeatherForecastService;
import com.lxq.cloud.module.email.utils.WeatherUtil;
import com.lxq.cloud.module.email.vo.TomorrowWeatherVO;
import com.lxq.common.core.exception.ServiceException;
import com.lxq.common.redis.service.RedisService;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WeatherForecastServiceTest
{
    private static final LocalDate TOMORROW = LocalDate.now(ZoneId.of("Asia/Shanghai")).plusDays(1);

    private final WeatherUtil weather = mock(WeatherUtil.class);
    private final RedisService redis = mock(RedisService.class);
    private final WeatherForecastService service = new WeatherForecastService(weather, redis);

    @Test
    void picksTomorrowByDateAndCachesTheCity()
    {
        Map<String, Object> cache = new HashMap<>();
        doAnswer(call -> cache.put(call.getArgument(0), call.getArgument(1)))
                .when(redis).setCacheObject(anyString(), any(), anyLong(), any());
        when(redis.getCacheObject(anyString())).thenAnswer(call -> cache.get(call.<String>getArgument(0)));
        when(weather.selectCityCode("大理", "云南")).thenReturn(new JSONObject("{\"code\":\"200\",\"location\":[{\"id\":\"101290201\"}]}"));
        when(weather.getDailyForecast("101290201")).thenReturn(new JSONObject("{\"code\":\"200\",\"daily\":["
                + day(TOMORROW.minusDays(1), "晴", "晴", 20, 8) + "," + day(TOMORROW, "多云", "晴", 14, 3) + "]}"));

        TomorrowWeatherVO expected = new TomorrowWeatherVO("云南", "大理", TOMORROW, "多云转晴", "101", 14, 3);
        assertThat(service.tomorrow("云南", "大理")).isEqualTo(expected);
        assertThat(service.tomorrow("云南", "大理")).isEqualTo(expected);
        verify(weather, times(1)).getDailyForecast("101290201");
    }

    @Test
    void failuresAreReportedWithoutInternalDetails()
    {
        when(weather.selectCityCode("大理", "云南")).thenThrow(new IllegalStateException("API Host 未配置"));
        assertThatThrownBy(() -> service.tomorrow("云南", "大理"))
                .isInstanceOf(ServiceException.class).hasMessage("暂时查不到大理明天的天气，请稍后再试");

        when(weather.selectCityCode("某地", "云南")).thenReturn(new JSONObject("{\"code\":\"404\"}"));
        assertThatThrownBy(() -> service.tomorrow("云南", "某地")).isInstanceOf(ServiceException.class);
    }

    private static String day(LocalDate date, String day, String night, int max, int min)
    {
        return "{\"fxDate\":\"" + date + "\",\"textDay\":\"" + day + "\",\"textNight\":\"" + night
                + "\",\"iconDay\":\"101\",\"tempMax\":\"" + max + "\",\"tempMin\":\"" + min + "\"}";
    }
}
