package com.lxq.cloud.module.resume.config;

import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * 拦截器注册。
 * 平台统一登录（网关 JWT + @RequiresLogin 注解鉴权）后，原自研令牌拦截器已移除，
 * 这里只保留全站 IP 封禁检查。
 */
@Configuration
@RequiredArgsConstructor
public class WebConfig implements WebMvcConfigurer {

    private final BanInterceptor banInterceptor;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        // 先执行封禁检查：被封 IP 全站 403（含静态页面）
        registry.addInterceptor(banInterceptor).addPathPatterns("/**").order(0);
    }
}
