package com.lxq.monomer.config;

import com.lxq.common.core.utils.JwtUtils;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 启动时将外部配置的 JWT 签名密钥注入 {@link JwtUtils}。
 * 生产环境务必通过 {@code JWT_SECRET} 环境变量提供固定强随机密钥，避免重启后令牌失效。
 */
@Component
public class JwtSecretInitializer
{
    private static final Logger log = LoggerFactory.getLogger(JwtSecretInitializer.class);

    @Value("${security.jwt.secret:}")
    private String jwtSecret;

    @PostConstruct
    public void init()
    {
        if (jwtSecret != null && !jwtSecret.isBlank())
        {
            JwtUtils.configureSecret(jwtSecret);
        }
        else
        {
            log.warn("[Security] 未配置 JWT_SECRET，已使用进程级随机签名密钥（服务重启后现有登录态将失效，生产环境请务必设置 JWT_SECRET）");
        }
    }
}
