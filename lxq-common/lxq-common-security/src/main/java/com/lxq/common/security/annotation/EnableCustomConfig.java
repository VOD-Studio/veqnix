package com.lxq.common.security.annotation;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Inherited;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.context.annotation.EnableAspectJAutoProxy;
import org.springframework.context.annotation.Import;
import org.springframework.scheduling.annotation.EnableAsync;
import com.lxq.common.security.config.ApplicationConfig;

/**
 * 单体化改造说明：原注解含 @MapperScan("com.lxq.**.mapper") 与 FeignAutoConfiguration 导入，
 * 已随微服务组件移除；mapper 扫描与各数据源装配由 lxq-monomer 的 config.ds.* 分组 @MapperScan 负责。
 *
 * @author lxq
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@Inherited
// 表示通过aop框架暴露该代理对象,AopContext能够访问
@EnableAspectJAutoProxy(exposeProxy = true)
// 开启线程异步执行
@EnableAsync
// 自动加载类
@Import({ ApplicationConfig.class })
public @interface EnableCustomConfig
{

}
