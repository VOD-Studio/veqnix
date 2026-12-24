package com.lxq.common.security.aspect;

import com.lxq.common.core.constant.SecurityConstants;
import com.lxq.common.core.context.SecurityContextHolder;
import com.lxq.common.core.utils.SpringUtils;
import com.lxq.common.security.annotation.RequiresLogin;
import com.lxq.common.security.annotation.RequiresPermissions;
import com.lxq.common.security.service.TokenService;
import com.lxq.system.api.model.LoginUser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.aop.aspectj.AspectJExpressionPointcut;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

/**
 * 类级鉴权注解回归：原切点只认方法注解，类上的 @RequiresLogin 形同虚设。
 */
class PreAuthorizeAspectTest
{
    @RequiresLogin
    public static class ClassLevelController
    {
        public String plain()
        {
            return "ok";
        }

        @RequiresPermissions("demo:secret:view")
        public String guarded()
        {
            return "secret";
        }
    }

    public static class UnannotatedController
    {
        public String open()
        {
            return "open";
        }
    }

    @BeforeAll
    static void initSpringUtils()
    {
        // AuthUtil 静态初始化经 SpringUtils 取 TokenService
        DefaultListableBeanFactory factory = new DefaultListableBeanFactory();
        factory.registerSingleton("tokenService", mock(TokenService.class));
        new SpringUtils().postProcessBeanFactory(factory);
    }

    @BeforeEach
    void bindRequest()
    {
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
    }

    @AfterEach
    void clear()
    {
        RequestContextHolder.resetRequestAttributes();
        SecurityContextHolder.remove();
    }

    private static ClassLevelController proxied()
    {
        AspectJProxyFactory factory = new AspectJProxyFactory(new ClassLevelController());
        factory.setProxyTargetClass(true);
        factory.addAspect(new PreAuthorizeAspect());
        return factory.getProxy();
    }

    private static void login(Set<String> permissions)
    {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer any");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        LoginUser user = new LoginUser();
        user.setPermissions(permissions);
        SecurityContextHolder.set(SecurityConstants.LOGIN_USER, user);
    }

    @Test
    void pointcutMatchesMethodsOfAnnotatedClasses() throws Exception
    {
        AspectJExpressionPointcut pointcut = new AspectJExpressionPointcut();
        pointcut.setExpression(PreAuthorizeAspect.POINTCUT_SIGN);
        assertTrue(pointcut.matches(ClassLevelController.class.getMethod("plain"), ClassLevelController.class),
                "类上标注即应切入其方法");
        assertFalse(pointcut.matches(UnannotatedController.class.getMethod("open"), UnannotatedController.class));
    }

    @Test
    void classLevelRequiresLoginIsEnforced()
    {
        ClassLevelController controller = proxied();
        assertThrows(com.lxq.common.core.exception.auth.NotLoginException.class, controller::plain);

        login(Set.of());
        assertEquals("ok", controller.plain());
    }

    @Test
    void classAndMethodAnnotationsAreBothEnforced()
    {
        ClassLevelController controller = proxied();
        login(Set.of());
        assertThrows(com.lxq.common.core.exception.auth.NotPermissionException.class, controller::guarded);

        login(Set.of("demo:secret:view"));
        assertDoesNotThrow(controller::guarded);
    }
}
