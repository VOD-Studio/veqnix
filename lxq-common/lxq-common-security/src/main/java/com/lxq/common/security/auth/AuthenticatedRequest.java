package com.lxq.common.security.auth;

import com.lxq.system.api.model.LoginUser;
import io.jsonwebtoken.Claims;
import jakarta.servlet.http.HttpServletRequest;

/** Servlet 鉴权的一次请求内快照，供 MVC 和 WebSocket 握手复用。 */
public record AuthenticatedRequest(String token, Claims claims, LoginUser loginUser)
{
    private static final String ATTRIBUTE = AuthenticatedRequest.class.getName();

    public static AuthenticatedRequest get(HttpServletRequest request)
    {
        return (AuthenticatedRequest) request.getAttribute(ATTRIBUTE);
    }

    public static LoginUser getLoginUser(HttpServletRequest request)
    {
        AuthenticatedRequest authentication = get(request);
        return authentication == null ? null : authentication.loginUser();
    }

    public static void set(HttpServletRequest request, AuthenticatedRequest authentication)
    {
        request.setAttribute(ATTRIBUTE, authentication);
    }
}
