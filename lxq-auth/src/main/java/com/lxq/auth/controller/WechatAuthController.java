package com.lxq.auth.controller;

import java.util.List;
import java.util.Map;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import com.lxq.auth.form.WechatBindBody;
import com.lxq.auth.form.WechatUnbindBody;
import com.lxq.auth.service.WechatLoginService;
import com.lxq.auth.wechat.WechatClient;
import com.lxq.auth.wechat.WechatProperties;
import com.lxq.common.core.domain.R;
import com.lxq.common.core.utils.StringUtils;
import com.lxq.common.security.service.TokenService;
import com.lxq.common.security.utils.SecurityUtils;
import com.lxq.system.api.domain.SysUserWechat;
import com.lxq.system.api.model.LoginUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * 微信登录/绑定 控制器（包 com.lxq.auth 自动挂 /auth 前缀）
 *
 * @author lxq
 */
@RestController
@Tag(name = "微信登录与绑定")
public class WechatAuthController
{
    @Autowired
    private WechatLoginService wechatLoginService;

    @Autowired
    private WechatProperties wechatProperties;

    @Autowired
    private WechatClient wechatClient;

    @Autowired
    private TokenService tokenService;

    /** 各平台是否启用（前端据此显隐微信入口）。 */
    @GetMapping("wechat/status")
    @Operation(summary = "微信登录开关状态")
    public R<Map<String, Boolean>> status()
    {
        return R.ok(Map.of(
                "websiteEnabled", wechatClient.isEnabled(WechatClient.PLATFORM_WEBSITE),
                "oaEnabled", wechatClient.isEnabled(WechatClient.PLATFORM_OA)));
    }

    /** 生成微信登录授权地址（匿名，整页跳转；redirect 为登录后回跳路径，随 state 存后端）。 */
    @GetMapping("wechat/login-url")
    @Operation(summary = "获取微信登录授权地址")
    public R<Map<String, String>> loginUrl(@RequestParam(value = "platform", defaultValue = "WEBSITE") String platform,
                                           @RequestParam(value = "redirect", required = false) String redirect)
    {
        return R.ok(Map.of("url", wechatLoginService.buildLoginUrl(platform, redirect)));
    }

    /** 生成已登录用户的绑定授权地址（state 关联当前用户）。 */
    @GetMapping("wechat/bind-url")
    @Operation(summary = "获取微信绑定授权地址（需登录）")
    public R<Map<String, String>> bindUrl(@RequestParam(value = "platform", defaultValue = "WEBSITE") String platform)
    {
        LoginUser loginUser = SecurityUtils.getLoginUser();
        return R.ok(Map.of("url", wechatLoginService.buildBindUrl(platform, loginUser.getUserid())));
    }

    /** 微信授权回调（微信 302 进入，处理完 302 回前端统一入口页）。 */
    @GetMapping("wechat/callback")
    @Operation(summary = "微信授权回调（302 重定向，不返回 JSON）")
    public void callback(@RequestParam("code") String code,
                         @RequestParam("state") String state,
                         @RequestParam(value = "platform", defaultValue = "WEBSITE") String platform,
                         HttpServletResponse response) throws Exception
    {
        String redirect = wechatLoginService.handleCallback(platform, code, state);
        response.sendRedirect(redirect);
    }

    /** 一次性登录票据换取 token（已绑定微信的登录终点）。 */
    @PostMapping("wechat/ticket")
    @Operation(summary = "登录票据换取 token")
    public R<?> exchangeTicket(@RequestBody Map<String, String> body)
    {
        String ticket = body == null ? null : body.get("ticket");
        if (StringUtils.isEmpty(ticket))
        {
            return R.fail("缺少登录票据");
        }
        LoginUser userInfo = wechatLoginService.exchangeTicket(ticket);
        return R.ok(tokenService.createToken(userInfo));
    }

    /** 画像票据预览（绑定页展示微信身份，只读不消费）。 */
    @GetMapping("wechat/ticket-info")
    @Operation(summary = "微信绑定票据信息预览")
    public R<Map<String, String>> ticketInfo(@RequestParam("ticket") String ticket)
    {
        SysUserWechat wechat = wechatLoginService.peekBindTicket(ticket);
        return R.ok(Map.of(
                "nickname", StringUtils.defaultString(wechat.getNickname()),
                "avatar", StringUtils.defaultString(wechat.getAvatar())));
    }

    /** 未绑定微信完成绑定（EXISTING 老账号+密码 / NEW 新邮箱+验证码），成功即登录。 */
    @PostMapping("wechat/bind")
    @Operation(summary = "完成微信绑定（已绑老账号或注册新账号）")
    public R<?> bind(@RequestBody WechatBindBody body)
    {
        LoginUser userInfo = wechatLoginService.completeBind(body);
        return R.ok(tokenService.createToken(userInfo));
    }

    /** 我的微信绑定列表。 */
    @GetMapping("wechat/binding")
    @Operation(summary = "我的微信绑定列表（需登录）")
    public R<List<SysUserWechat>> binding()
    {
        LoginUser loginUser = SecurityUtils.getLoginUser();
        return R.ok(wechatLoginService.listMyBindings(loginUser.getUserid()));
    }

    /** 解绑微信（密码或邮箱验证码验证身份）。 */
    @DeleteMapping("wechat/unbind")
    @Operation(summary = "解绑微信（需登录，需身份验证）")
    public R<?> unbind(@RequestBody WechatUnbindBody body)
    {
        LoginUser loginUser = SecurityUtils.getLoginUser();
        wechatLoginService.unbind(loginUser, body);
        return R.ok();
    }
}
