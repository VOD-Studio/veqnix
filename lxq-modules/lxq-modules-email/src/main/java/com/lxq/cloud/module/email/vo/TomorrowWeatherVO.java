package com.lxq.cloud.module.email.vo;

import java.time.LocalDate;

/**
 * 某座城市明天的天气，温度单位为摄氏度。
 *
 * @param text 天气文字，白天与夜间不同时为「多云转晴」
 * @param icon 白天的和风天气图标代码
 */
public record TomorrowWeatherVO(String province, String city, LocalDate date, String text, String icon,
                                int tempMax, int tempMin) {
}
