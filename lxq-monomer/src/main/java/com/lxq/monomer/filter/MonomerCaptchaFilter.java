package com.lxq.monomer.filter;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.stereotype.Component;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.lxq.common.core.utils.ServletUtils;
import com.lxq.common.core.utils.StringUtils;
import com.lxq.monomer.properties.SecurityProperties;
import com.lxq.monomer.service.ValidateCodeService;

import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;

/**
 * 登录验证码校验过滤器（原网关 ValidateCodeFilter 的 servlet 移植版，order=-150）。
 * 仅拦 /auth/login（/auth/register 的 code 字段是邮箱验证码，不在此校验）；security.captcha.enabled=false 时直通。
 * 读取 JSON body 中的 code/uuid 与 Redis 比对；读过的 body 用包装器回放给下游。
 *
 * @author lxq
 */
@Component
public class MonomerCaptchaFilter implements Filter
{
    private static final String[] VALIDATE_URL = { "/auth/login" };

    @Autowired
    private ValidateCodeService validateCodeService;

    @Autowired
    private SecurityProperties securityProperties;

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException
    {
        HttpServletRequest httpRequest = (HttpServletRequest) request;

        boolean needCheck = StringUtils.equalsAnyIgnoreCase(RequestPaths.of(httpRequest), VALIDATE_URL)
                && Boolean.TRUE.equals(securityProperties.getCaptcha().getEnabled());
        if (!needCheck)
        {
            chain.doFilter(request, response);
            return;
        }

        String body;
        try (java.io.InputStream is = httpRequest.getInputStream())
        {
            body = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8)).lines()
                    .collect(Collectors.joining("\n"));
        }
        try
        {
            // 空请求体解析为 null：按"验证码不能为空"拒绝，而不是 NPE 后回 msg=null
            JSONObject obj = JSON.parseObject(body);
            validateCodeService.checkCaptcha(obj == null ? null : obj.getString("code"), obj == null ? null : obj.getString("uuid"));
        }
        catch (Exception e)
        {
            ServletUtils.renderString((jakarta.servlet.http.HttpServletResponse) response,
                    JSON.toJSONString(com.lxq.common.core.domain.R.fail(500, e.getMessage())));
            return;
        }
        chain.doFilter(new CachedBodyRequest(httpRequest, body.getBytes(StandardCharsets.UTF_8)), response);
    }

    /** 回放已消费的请求体 */
    static class CachedBodyRequest extends HttpServletRequestWrapper
    {
        private final byte[] body;

        CachedBodyRequest(HttpServletRequest request, byte[] body)
        {
            super(request);
            this.body = body;
        }

        @Override
        public ServletInputStream getInputStream()
        {
            java.io.ByteArrayInputStream bais = new java.io.ByteArrayInputStream(body);
            return new ServletInputStream()
            {
                @Override
                public boolean isFinished()
                {
                    return bais.available() == 0;
                }

                @Override
                public boolean isReady()
                {
                    return true;
                }

                @Override
                public void setReadListener(ReadListener listener)
                {
                }

                @Override
                public int read()
                {
                    return bais.read();
                }
            };
        }

        @Override
        public BufferedReader getReader()
        {
            return new BufferedReader(new InputStreamReader(getInputStream(), StandardCharsets.UTF_8));
        }
    }

    @Configuration
    static class Registration
    {
        @Bean
        public FilterRegistrationBean<MonomerCaptchaFilter> platformCaptchaFilterRegistration(MonomerCaptchaFilter filter)
        {
            FilterRegistrationBean<MonomerCaptchaFilter> registration = new FilterRegistrationBean<>(filter);
            registration.setOrder(-150);
            registration.addUrlPatterns("/auth/*");
            registration.setName("platformCaptchaFilter");
            return registration;
        }
    }
}
