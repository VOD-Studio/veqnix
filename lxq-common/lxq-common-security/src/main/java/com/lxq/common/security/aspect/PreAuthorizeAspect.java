package com.lxq.common.security.aspect;

import java.lang.reflect.Method;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Pointcut;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.aop.support.AopUtils;
import org.springframework.core.annotation.AnnotationUtils;
import org.springframework.stereotype.Component;
import com.lxq.common.security.annotation.RequiresLogin;
import com.lxq.common.security.annotation.RequiresPermissions;
import com.lxq.common.security.annotation.RequiresRoles;
import com.lxq.common.security.auth.AuthUtil;

/**
 * 基于 Spring Aop 的注解鉴权
 *
 * <p>注解可标在类上（作用于该类全部方法）或方法上；两处都有时都要满足（先类后方法）。
 * 原先切点只认方法注解，类上标的 @RequiresLogin 实际不生效——只是恰好被鉴权过滤器的登录强制掩盖了。</p>
 *
 * @author kong
 */
@Aspect
@Component
public class PreAuthorizeAspect
{
    /**
     * 构建
     */
    public PreAuthorizeAspect()
    {
    }

    /**
     * 定义AOP签名 (切入所有使用鉴权注解的方法，以及标了鉴权注解的类中的方法)
     */
    public static final String POINTCUT_SIGN = " @annotation(com.lxq.common.security.annotation.RequiresLogin) || "
            + "@annotation(com.lxq.common.security.annotation.RequiresPermissions) || "
            + "@annotation(com.lxq.common.security.annotation.RequiresRoles) || "
            + "@within(com.lxq.common.security.annotation.RequiresLogin) || "
            + "@within(com.lxq.common.security.annotation.RequiresPermissions) || "
            + "@within(com.lxq.common.security.annotation.RequiresRoles)";

    /**
     * 声明AOP签名
     */
    @Pointcut(POINTCUT_SIGN)
    public void pointcut()
    {
    }

    /**
     * 环绕切入
     *
     * @param joinPoint 切面对象
     * @return 底层方法执行后的返回值
     * @throws Throwable 底层方法抛出的异常
     */
    @Around("pointcut()")
    public Object around(ProceedingJoinPoint joinPoint) throws Throwable
    {
        // 注解鉴权
        MethodSignature signature = (MethodSignature) joinPoint.getSignature();
        Class<?> targetClass = joinPoint.getTarget() == null ? signature.getMethod().getDeclaringClass()
                : AopUtils.getTargetClass(joinPoint.getTarget());
        checkClassAnnotation(targetClass);
        checkMethodAnnotation(signature.getMethod());
        // 执行原有逻辑
        return joinPoint.proceed();
    }

    /**
     * 对一个类进行注解检查（类上的注解作用于其全部方法）
     */
    public void checkClassAnnotation(Class<?> type)
    {
        check(AnnotationUtils.findAnnotation(type, RequiresLogin.class),
                AnnotationUtils.findAnnotation(type, RequiresRoles.class),
                AnnotationUtils.findAnnotation(type, RequiresPermissions.class));
    }

    /**
     * 对一个Method对象进行注解检查
     */
    public void checkMethodAnnotation(Method method)
    {
        check(method.getAnnotation(RequiresLogin.class), method.getAnnotation(RequiresRoles.class),
                method.getAnnotation(RequiresPermissions.class));
    }

    private void check(RequiresLogin requiresLogin, RequiresRoles requiresRoles, RequiresPermissions requiresPermissions)
    {
        // 校验 @RequiresLogin 注解
        if (requiresLogin != null)
        {
            enforceLogin();
        }
        // 校验 @RequiresRoles 注解
        if (requiresRoles != null)
        {
            enforceRoles(requiresRoles);
        }
        // 校验 @RequiresPermissions 注解
        if (requiresPermissions != null)
        {
            enforcePermissions(requiresPermissions);
        }
    }

    protected void enforceLogin()
    {
        AuthUtil.checkLogin();
    }

    protected void enforceRoles(RequiresRoles requiresRoles)
    {
        AuthUtil.checkRole(requiresRoles);
    }

    protected void enforcePermissions(RequiresPermissions requiresPermissions)
    {
        AuthUtil.checkPermi(requiresPermissions);
    }
}
