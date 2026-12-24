package com.lxq.common.security.interceptor;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.AsyncHandlerInterceptor;
import com.lxq.common.core.constant.SecurityConstants;
import com.lxq.common.core.context.SecurityContextHolder;
import com.lxq.common.core.utils.ServletUtils;
import com.lxq.common.core.utils.StringUtils;
import com.lxq.common.security.auth.AuthUtil;
import com.lxq.common.security.auth.AuthenticatedRequest;
import com.lxq.common.security.utils.SecurityUtils;
import com.lxq.system.api.model.LoginUser;

/**
 * 自定义请求头拦截器，将Header数据封装到线程变量中方便获取
 * 注意：此拦截器会同时验证当前用户有效期自动刷新有效期
 *
 * @author lxq
 */
public class HeaderInterceptor implements AsyncHandlerInterceptor
{
    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception
    {
        if (!(handler instanceof HandlerMethod))
        {
            return true;
        }

        SecurityContextHolder.setUserId(ServletUtils.getHeader(request, SecurityConstants.DETAILS_USER_ID));
        SecurityContextHolder.setUserName(ServletUtils.getHeader(request, SecurityConstants.DETAILS_USERNAME));
        SecurityContextHolder.setUserKey(ServletUtils.getHeader(request, SecurityConstants.USER_KEY));

        LoginUser loginUser = AuthenticatedRequest.getLoginUser(request);
        if (loginUser == null)
        {
            String token = SecurityUtils.getToken(request);
            if (StringUtils.isNotEmpty(token))
            {
                loginUser = AuthUtil.getLoginUser(token);
            }
        }
        if (loginUser != null)
        {
            AuthUtil.verifyLoginUserExpire(loginUser);
            SecurityContextHolder.set(SecurityConstants.LOGIN_USER, loginUser);
        }
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex)
            throws Exception
    {
        SecurityContextHolder.remove();
    }
}
