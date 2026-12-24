package com.lxq.common.security.aspect;

import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.core.Ordered;
import org.springframework.stereotype.Component;
import com.lxq.common.core.constant.SecurityConstants;
import com.lxq.common.core.exception.InnerAuthException;
import com.lxq.common.core.utils.ServletUtils;
import com.lxq.common.core.utils.StringUtils;
import com.lxq.common.security.annotation.InnerAuth;

/**
 * 内部服务调用验证处理
 *
 * <p>单体化改造：新增本地内部调用旁路——com.lxq.monomer.local 的本地实现直调
 * @InnerAuth 端点所在 Controller 时无 from-source 头，经 ThreadLocal 标记放行
 * （外部 HTTP 请求的 from-source 头已被 AuthenticationFilter 剥离，语义不变）。
 *
 * @author lxq
 */
@Aspect
@Component
public class InnerAuthAspect implements Ordered
{
    /** 本地内部调用标记（monomer local 实现使用，见 InnerLocalCallRunner） */
    private static final ThreadLocal<Boolean> LOCAL_INNER_CALL = new ThreadLocal<>();

    public static void beginLocalInner()
    {
        LOCAL_INNER_CALL.set(Boolean.TRUE);
    }

    public static void endLocalInner()
    {
        LOCAL_INNER_CALL.remove();
    }

    /** 当前线程是否已处于本地内部调用中（嵌套调用据此决定退出时是否清除标记） */
    public static boolean isLocalInner()
    {
        return Boolean.TRUE.equals(LOCAL_INNER_CALL.get());
    }

    @Around("@annotation(innerAuth)")
    public Object innerAround(ProceedingJoinPoint point, InnerAuth innerAuth) throws Throwable
    {
        if (Boolean.TRUE.equals(LOCAL_INNER_CALL.get()))
        {
            return point.proceed();
        }
        String source = ServletUtils.getRequest().getHeader(SecurityConstants.FROM_SOURCE);
        // 内部请求验证
        if (!StringUtils.equals(SecurityConstants.INNER, source))
        {
            throw new InnerAuthException("没有内部访问权限，不允许访问");
        }

        String userid = ServletUtils.getRequest().getHeader(SecurityConstants.DETAILS_USER_ID);
        String username = ServletUtils.getRequest().getHeader(SecurityConstants.DETAILS_USERNAME);
        // 用户信息验证
        if (innerAuth.isUser() && (StringUtils.isEmpty(userid) || StringUtils.isEmpty(username)))
        {
            throw new InnerAuthException("没有设置用户信息，不允许访问 ");
        }
        return point.proceed();
    }

    /**
     * 确保在权限认证aop执行前执行
     */
    @Override
    public int getOrder()
    {
        return Ordered.HIGHEST_PRECEDENCE + 1;
    }
}
