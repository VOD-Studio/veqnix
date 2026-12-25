package com.lxq.common.security.auth;

import com.lxq.common.core.utils.ServletUtils;
import com.lxq.common.core.utils.StringUtils;
import jakarta.servlet.http.HttpServletRequest;

/**
 * 发起登录的设备。App 通过请求头声明自己和机型；浏览器与旧版 App 按 User-Agent 给出粗略名称。
 *
 * <p>请求头由客户端自行填写，只决定本次会话的有效期和展示名称，不能作为鉴权依据。</p>
 */
public record LoginDevice(boolean app, String name)
{
    /** 原生 App 登录时固定为 app */
    public static final String CLIENT_HEADER = "X-LXQ-Client";
    /** 机型名称，按 UTF-8 做 URL 编码 */
    public static final String DEVICE_HEADER = "X-LXQ-Device";

    private static final String APP_CLIENT = "app";
    private static final int MAX_NAME_LENGTH = 40;

    public static LoginDevice of(HttpServletRequest request)
    {
        if (request == null)
        {
            return new LoginDevice(false, "未知设备");
        }
        String agent = StringUtils.nvl(request.getHeader("User-Agent"), "");
        if (!APP_CLIENT.equals(request.getHeader(CLIENT_HEADER)))
        {
            return new LoginDevice(false, browserName(agent));
        }
        String name = StringUtils.nvl(request.getHeader(DEVICE_HEADER), "");
        try
        {
            name = ServletUtils.urlDecode(name);
        }
        catch (IllegalArgumentException malformed)
        {
            name = "";
        }
        name = name.replaceAll("[\\p{Cntrl}\\p{Cf}]", "").strip();
        if (name.codePointCount(0, name.length()) > MAX_NAME_LENGTH)
        {
            name = name.substring(0, name.offsetByCodePoints(0, MAX_NAME_LENGTH));
        }
        return new LoginDevice(true, name.isEmpty() ? "手机 App" : name);
    }

    /** 只需让本人认出是哪台设备，不追求完整识别。 */
    private static String browserName(String agent)
    {
        String system = agent.contains("Windows") ? "Windows"
                : agent.contains("iPhone") ? "iPhone"
                : agent.contains("iPad") ? "iPad"
                : agent.contains("Android") ? "Android"
                : agent.contains("Mac OS X") ? "macOS"
                : agent.contains("Linux") ? "Linux" : "";
        // Edge、微信等的 UA 都带 Chrome 或 Safari，须先判断。
        String browser = agent.contains("YunmenhuApp/") ? "云门户 App"
                : agent.contains("MicroMessenger/") ? "微信"
                : agent.contains("Edg") ? "Edge"
                : agent.contains("Firefox/") || agent.contains("FxiOS/") ? "Firefox"
                : agent.contains("Chrome/") || agent.contains("CriOS/") ? "Chrome"
                : agent.contains("Safari/") ? "Safari" : "";
        if (system.isEmpty() && browser.isEmpty())
        {
            return "未知设备";
        }
        return system.isEmpty() || browser.isEmpty() ? system + browser : browser + " · " + system;
    }
}
