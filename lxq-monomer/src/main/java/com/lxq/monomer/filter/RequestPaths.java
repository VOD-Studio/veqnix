package com.lxq.monomer.filter;

import jakarta.servlet.http.HttpServletRequest;

/**
 * 过滤器做路径判定（白名单/验证码/受限放行）统一用的请求路径。
 *
 * <p>不能用 {@link HttpServletRequest#getRequestURI()}：它是未解码、未剥离 {@code ;} 路径参数的原始串，
 * 而 Spring MVC 路由前会剥离 {@code ;...} 并解码。两边看到的路径不一致时，{@code /auth/login;x}
 * 在过滤器眼里"不是登录接口"（跳过验证码），到了 MVC 却照常路由到登录接口。</p>
 *
 * <p>这里取容器映射用的 servletPath + pathInfo（已解码、已剥离路径参数、已归一化 {@code ..}），
 * 与实际处理请求的路径一致；DispatcherServlet 映射在 "/" 时 servletPath 即完整路径（不含 context-path）。</p>
 *
 * @author lxq
 */
final class RequestPaths
{
    private RequestPaths()
    {
    }

    static String of(HttpServletRequest request)
    {
        String servletPath = request.getServletPath();
        String pathInfo = request.getPathInfo();
        String path = (servletPath == null ? "" : servletPath) + (pathInfo == null ? "" : pathInfo);
        return path.isEmpty() ? request.getRequestURI() : path;
    }
}
