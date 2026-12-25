package com.lxq.monomer.local;

import cn.hutool.json.JSONObject;
import com.lxq.cloud.module.email.utils.WeatherUtil;
import com.lxq.common.core.config.ExternalApiTester;
import com.lxq.common.core.exception.ServiceException;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 供「模型配置」测试和风天气 EdDSA 凭据的独立测试器，避免与配置控制器产生循环依赖。
 */
@Component
public class QWeatherExternalApiTester implements ExternalApiTester
{
    private final WeatherUtil weatherUtil;

    public QWeatherExternalApiTester(WeatherUtil weatherUtil)
    {
        this.weatherUtil = weatherUtil;
    }

    @Override
    public Map<String, Object> testQWeather(String host, String privateKeyPem, String kid, String sub)
    {
        try
        {
            JSONObject weather = weatherUtil.testRealWeatherWithCredentials(host, privateKeyPem, kid, sub, "北京", "北京");
            if (!"200".equals(weather.getStr("code")))
            {
                throw new ServiceException("和风天气接口返回状态异常: " + weather.getStr("code"));
            }
            JSONObject now = weather.getJSONObject("now");
            String location = weather.getStr("_locationName", "北京");
            String reply = location + "：" + now.getStr("text", "") + " " + now.getStr("temp", "") + "℃"
                    + "（体感 " + now.getStr("feelsLike", "-") + "℃，湿度 " + now.getStr("humidity", "-") + "%）";
            return Map.of("reply", reply, "location", location);
        }
        catch (ServiceException ex)
        {
            throw ex;
        }
        catch (Exception ex)
        {
            throw new ServiceException("和风天气测试失败：" + ex.getMessage());
        }
    }
}
