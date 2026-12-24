package com.lxq.cloud.module.im.federation;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Collections;
import java.util.List;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** 独立于站内登录使用 Kizuna 共享密钥。只匹配适配路由。 */
@Configuration
@ConditionalOnProperty(name = "lxq.im.federation.enabled", havingValue = "true")
public class ImFederationAdapterSecurity implements WebMvcConfigurer
{
    public static final String AUTHENTICATED_REQUEST = ImFederationAdapterSecurity.class.getName() + ".authenticated";

    private final byte[] expected;

    public ImFederationAdapterSecurity(@Value("${lxq.im.federation.adapter-secret:}") String secret)
    {
        if (secret.isBlank()) throw new IllegalArgumentException("联邦已启用，但 lxq.im.federation.adapter-secret 未配置");
        expected = ("Bearer " + secret).getBytes(StandardCharsets.UTF_8);
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry)
    {
        registry.addInterceptor(new HandlerInterceptor()
        {
            @Override
            public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception
            {
                List<String> values = Collections.list(request.getHeaders(HttpHeaders.AUTHORIZATION));
                if (values.size() == 1
                        && MessageDigest.isEqual(expected, values.get(0).getBytes(StandardCharsets.UTF_8)))
                {
                    request.setAttribute(AUTHENTICATED_REQUEST, Boolean.TRUE);
                    return true;
                }
                response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                response.setCharacterEncoding(StandardCharsets.UTF_8.name());
                response.getWriter().write("""
                        {"error":{"code":"UNAUTHORIZED","message":"需要边车认证","retryable":false}}
                        """);
                return false;
            }
        }).addPathPatterns(ImFederationAdapterController.PATH, ImFederationAdapterController.PATH + "/**").order(-1000);
    }
}
