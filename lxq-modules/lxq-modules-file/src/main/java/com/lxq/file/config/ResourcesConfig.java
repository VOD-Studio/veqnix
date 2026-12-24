package com.lxq.file.config;

import java.io.File;
import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.CacheControl;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * 通用映射配置
 * 
 * @author lxq
 */
@Configuration
public class ResourcesConfig implements WebMvcConfigurer
{
    /**
     * 上传文件存储在本地的根路径
     */
    @Value("${file.path}")
    private String localFilePath;

    /**
     * 资源映射路径 前缀
     */
    @Value("${file.prefix}")
    public String localFilePrefix;

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry)
    {
        /** 本地文件上传路径（单体化改造：静态资源映射不吃模块前缀注入，双注册 /statics/** 与
         *  /file/statics/**——后者与网关时代外部 URL 约定一致，白名单两条都在） */
        registry.addResourceHandler(localFilePrefix + "/**", "/file" + localFilePrefix + "/**")
                .addResourceLocations("file:" + localFilePath + File.separator);
        /** 内置聊天表情包（IM 大表情）：classpath 打包资源，路径比磁盘映射更具体故优先命中；
         *  content 正则只认 /file/statics/ 前缀，因此表情包消息可直接复用 msgType=2 图片消息。
         *  资源不可变，放开浏览器缓存 30 天。 */
        registry.addResourceHandler("/file" + localFilePrefix + "/stickers/**", localFilePrefix + "/stickers/**")
                .addResourceLocations("classpath:/stickers/")
                .setCacheControl(CacheControl.maxAge(Duration.ofDays(30)).cachePublic());
    }
    
    /**
     * 开启跨域
     */
    @Override
    public void addCorsMappings(CorsRegistry registry) {
        // 设置允许跨域的路由
        registry.addMapping(localFilePrefix + "/**");
        registry.addMapping("/file" + localFilePrefix + "/**")
                // 设置允许跨域请求的域名
                .allowedOrigins("*")
                // 设置允许的方法
                .allowedMethods("GET");
    }
}