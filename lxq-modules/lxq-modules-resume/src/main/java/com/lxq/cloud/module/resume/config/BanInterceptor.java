package com.lxq.cloud.module.resume.config;

import com.lxq.cloud.module.resume.service.IpService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * IP 封禁拦截器：被封禁的 IP 无法使用本系统（全部请求一律 403）。
 * 页面请求返回提示页，接口请求返回 JSON。
 */
@Component
@RequiredArgsConstructor
public class BanInterceptor implements HandlerInterceptor {

    private final IpService ipService;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        String ip = ipService.resolveIp(request);
        if (!ipService.isBanned(ip)) {
            return true;
        }
        response.setStatus(403);
        response.setCharacterEncoding("UTF-8");
        String accept = request.getHeader("Accept");
        if (accept != null && accept.contains("text/html")) {
            response.setContentType("text/html;charset=UTF-8");
            response.getWriter().write(
                    "<!DOCTYPE html><html lang=\"zh-CN\"><head><meta charset=\"UTF-8\"><title>访问受限</title></head>"
                    + "<body style=\"display:flex;align-items:center;justify-content:center;height:100vh;margin:0;"
                    + "font-family:'PingFang SC','Microsoft YaHei',sans-serif;background:#f4f6fa\">"
                    + "<div style=\"text-align:center;color:#1f2d3d\">"
                    + "<div style=\"font-size:52px\">🚫</div>"
                    + "<h2>访问受限</h2>"
                    + "<p style=\"color:#8492a6\">您的 IP（" + ip + "）已被封禁，无法使用本系统。如有疑问请联系管理员。</p>"
                    + "</div></body></html>");
        } else {
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write("{\"message\":\"您的 IP 已被封禁，无法使用本系统\"}");
        }
        return false;
    }
}
