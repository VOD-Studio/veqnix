package com.lxq.monomer.config;

import static org.springframework.web.method.HandlerTypePredicate.forBasePackage;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.PathMatchConfigurer;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * 模块路径前缀注入（替代原网关 StripPrefix=1 路由表；Controller 零改动）。
 *
 * <p>前缀映射与网关时代一致：前端 URL 原样到达单体，按模块包名给 @RequestMapping 补前缀后匹配。
 * im 模块不加前缀（原生 /api/im/** 与 /ws/chat，与网关两条不裁剪路由一致）。
 *
 * @author lxq
 */
@Configuration
public class ModulePathPrefixConfig implements WebMvcConfigurer
{
    @Override
    public void configurePathMatch(PathMatchConfigurer configurer)
    {
        configurer.addPathPrefix("/auth", forBasePackage("com.lxq.auth"));
        configurer.addPathPrefix("/code", forBasePackage("com.lxq.gen"));
        configurer.addPathPrefix("/schedule", forBasePackage("com.lxq.job"));
        configurer.addPathPrefix("/system", forBasePackage("com.lxq.system"));
        configurer.addPathPrefix("/file", forBasePackage("com.lxq.file"));
        configurer.addPathPrefix("/email", forBasePackage("com.lxq.cloud.module.email"));
        configurer.addPathPrefix("/resume", forBasePackage("com.lxq.cloud.module.resume"));
        configurer.addPathPrefix("/ai", forBasePackage("com.lxq.cloud.module.ai"));
        // com.lxq.cloud.module.im 不加前缀
        configurer.addPathPrefix("/forum", forBasePackage("com.lxq.cloud.module.forum"));
    }
}
