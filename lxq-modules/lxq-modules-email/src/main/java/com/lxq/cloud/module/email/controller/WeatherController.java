package com.lxq.cloud.module.email.controller;

import com.lxq.cloud.module.email.entity.EmailRecipient;
import com.lxq.cloud.module.email.service.EmailRecipientService;
import com.lxq.cloud.module.email.service.WeatherForecastService;
import com.lxq.cloud.module.email.vo.TomorrowWeatherVO;
import com.lxq.common.core.domain.R;
import com.lxq.common.security.annotation.RequiresLogin;
import com.lxq.common.security.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 订阅城市的天气
 */
@RestController
@RequestMapping("/api/weather")
@RequiresLogin
@RequiredArgsConstructor
public class WeatherController {

    private final EmailRecipientService recipientService;
    private final WeatherForecastService forecastService;

    /**
     * 本人某条订阅所在城市明天的天气
     *
     * @param id 订阅 ID，只能查自己的订阅
     */
    @GetMapping("/tomorrow")
    public R<TomorrowWeatherVO> tomorrow(@RequestParam Long id) {
        EmailRecipient recipient = recipientService.getForUser(id, SecurityUtils.getUserId(), false);
        return R.ok(forecastService.tomorrow(recipient.getProvince(), recipient.getCity()));
    }
}
