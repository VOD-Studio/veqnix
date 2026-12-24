package com.lxq.monomer.filter;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;

import com.lxq.common.core.utils.StringUtils;
import com.lxq.common.core.utils.html.EscapeUtil;
import com.lxq.monomer.properties.SecurityProperties;

import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;

/**
 * XSS 过滤器（原网关 XssFilter 的 servlet 移植版，order=-140；security.xss.enabled 控制，dev 默认关）。
 * 仅处理 JSON 请求体（GET/DELETE 跳过；excludeUrls 跳过），清洗后以包装器回放。
 *
 * @author lxq
 */
@Component
public class MonomerXssFilter implements Filter
{
    @Autowired
    private SecurityProperties securityProperties;

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException
    {
        HttpServletRequest httpRequest = (HttpServletRequest) request;

        if (!Boolean.TRUE.equals(securityProperties.getXss().getEnabled()))
        {
            chain.doFilter(request, response);
            return;
        }
        HttpMethod method = HttpMethod.valueOf(httpRequest.getMethod());
        if (HttpMethod.GET.equals(method) || HttpMethod.DELETE.equals(method))
        {
            chain.doFilter(request, response);
            return;
        }
        String contentType = httpRequest.getContentType();
        if (contentType == null || !contentType.toLowerCase().startsWith(MediaType.APPLICATION_JSON_VALUE.toLowerCase()))
        {
            chain.doFilter(request, response);
            return;
        }
        if (StringUtils.matches(RequestPaths.of(httpRequest), securityProperties.getXss().getExcludeUrls()))
        {
            chain.doFilter(request, response);
            return;
        }

        String body;
        try (java.io.InputStream is = httpRequest.getInputStream();
                BufferedReader reader = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8)))
        {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null)
            {
                sb.append(line);
            }
            body = sb.toString();
        }
        String cleaned = EscapeUtil.clean(body);
        chain.doFilter(new MonomerCaptchaFilter.CachedBodyRequest(httpRequest,
                cleaned.getBytes(StandardCharsets.UTF_8)), response);
    }

    @Configuration
    static class Registration
    {
        @Bean
        public FilterRegistrationBean<MonomerXssFilter> platformXssFilterRegistration(MonomerXssFilter filter)
        {
            FilterRegistrationBean<MonomerXssFilter> registration = new FilterRegistrationBean<>(filter);
            registration.setOrder(-140);
            registration.addUrlPatterns("/system/*", "/email/*", "/resume/*", "/ai/*", "/auth/*");
            registration.setName("platformXssFilter");
            return registration;
        }
    }
}
