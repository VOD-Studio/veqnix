package com.lxq.monomer.config;

import java.util.Properties;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.google.code.kaptcha.impl.DefaultKaptcha;
import com.google.code.kaptcha.util.Config;

import static com.google.code.kaptcha.Constants.*;

/**
 * 平台验证码 kaptcha 生产者（原网关 CaptchaConfig 移植）。
 * bean 名沿用 platform 前缀（历史原因，注入方按名引用，保持不动）。
 *
 * @author lxq
 */
@Configuration("platformCaptchaConfig")
public class CaptchaConfig
{
    @Bean(name = "platformCaptchaProducer")
    public DefaultKaptcha getKaptchaBean()
    {
        DefaultKaptcha defaultKaptcha = new DefaultKaptcha();
        Properties properties = new Properties();
        // 与登录卡片视觉对齐：无边框、130x44 对应输入框高度 1:1 显示、深蓝灰字色
        properties.setProperty(KAPTCHA_BORDER, "no");
        properties.setProperty(KAPTCHA_TEXTPRODUCER_FONT_COLOR, "31,45,61");
        properties.setProperty(KAPTCHA_IMAGE_WIDTH, "130");
        properties.setProperty(KAPTCHA_IMAGE_HEIGHT, "44");
        properties.setProperty(KAPTCHA_TEXTPRODUCER_FONT_SIZE, "32");
        properties.setProperty(KAPTCHA_SESSION_CONFIG_KEY, "kaptchaCode");
        properties.setProperty(KAPTCHA_TEXTPRODUCER_CHAR_LENGTH, "4");
        properties.setProperty(KAPTCHA_TEXTPRODUCER_CHAR_SPACE, "4");
        properties.setProperty(KAPTCHA_TEXTPRODUCER_FONT_NAMES, "Arial,Courier");
        properties.setProperty(KAPTCHA_NOISE_COLOR, "176,196,222");
        properties.setProperty(KAPTCHA_OBSCURIFICATOR_IMPL, "com.google.code.kaptcha.impl.ShadowGimpy");
        defaultKaptcha.setConfig(new Config(properties));
        return defaultKaptcha;
    }

    @Bean(name = "platformCaptchaProducerMath")
    public DefaultKaptcha getKaptchaBeanMath()
    {
        DefaultKaptcha defaultKaptcha = new DefaultKaptcha();
        Properties properties = new Properties();
        // 与登录卡片视觉对齐：无边框、130x44 对应输入框高度 1:1 显示、深蓝灰字色
        properties.setProperty(KAPTCHA_BORDER, "no");
        properties.setProperty(KAPTCHA_TEXTPRODUCER_FONT_COLOR, "31,45,61");
        properties.setProperty(KAPTCHA_IMAGE_WIDTH, "130");
        properties.setProperty(KAPTCHA_IMAGE_HEIGHT, "44");
        properties.setProperty(KAPTCHA_TEXTPRODUCER_FONT_SIZE, "30");
        properties.setProperty(KAPTCHA_SESSION_CONFIG_KEY, "kaptchaCodeMath");
        properties.setProperty(KAPTCHA_TEXTPRODUCER_IMPL, "com.lxq.monomer.config.KaptchaTextCreator");
        properties.setProperty(KAPTCHA_TEXTPRODUCER_CHAR_SPACE, "4");
        properties.setProperty(KAPTCHA_TEXTPRODUCER_CHAR_LENGTH, "6");
        properties.setProperty(KAPTCHA_TEXTPRODUCER_FONT_NAMES, "Arial,Courier");
        properties.setProperty(KAPTCHA_NOISE_COLOR, "white");
        properties.setProperty(KAPTCHA_NOISE_IMPL, "com.google.code.kaptcha.impl.NoNoise");
        properties.setProperty(KAPTCHA_OBSCURIFICATOR_IMPL, "com.google.code.kaptcha.impl.ShadowGimpy");
        defaultKaptcha.setConfig(new Config(properties));
        return defaultKaptcha;
    }
}
