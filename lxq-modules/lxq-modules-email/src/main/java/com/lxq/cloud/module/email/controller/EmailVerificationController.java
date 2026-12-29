package com.lxq.cloud.module.email.controller;

import com.lxq.cloud.module.email.utils.MailUtils;
import com.lxq.common.core.constant.EmailVerificationConstants;
import com.lxq.common.core.domain.R;
import com.lxq.common.security.annotation.InnerAuth;
import lombok.RequiredArgsConstructor;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 认证中心专用的验证码发信端点，不承载验证码状态。 */
@RestController
@RequestMapping("/api/verification/inner")
@RequiredArgsConstructor
@Tag(name = "内部邮箱验证服务")
public class EmailVerificationController
{
    private final MailUtils mailUtils;

    @org.springframework.beans.factory.annotation.Value("${PORTAL_ORIGIN:${social.qq.portal-origin:}}")
    private String portalOrigin;

    // Never put the address or one-time code into a link, browser history or mail scanner request.
    static String returnLink(String scene, String origin)
    {
        if (!EmailVerificationConstants.SCENE_CHANGE_EMAIL.equals(scene) || origin == null
                || !origin.matches("https://[A-Za-z0-9.-]+(?::[0-9]{1,5})?/?"))
        {
            return "";
        }
        return "<p><a href=\"" + origin.replaceFirst("/$", "") + "/app/verify-email\">返回云门户填写验证码</a></p>";
    }

    @InnerAuth
    @PostMapping("/send")
    @Operation(summary = "认证中心内部发送验证码邮件")
    public R<Void> send(@RequestParam("email") String email,
                        @RequestParam("code") String code,
                        @RequestParam("scene") String scene)
    {
        String normalizedScene = EmailVerificationConstants.normalizeScene(scene);
        String purpose = switch (normalizedScene)
        {
            case EmailVerificationConstants.SCENE_REGISTER -> "注册云门户账号";
            case EmailVerificationConstants.SCENE_RESET_PASSWORD -> "找回云门户密码";
            case EmailVerificationConstants.SCENE_CHANGE_PASSWORD -> "修改云门户密码";
            case EmailVerificationConstants.SCENE_CHANGE_EMAIL -> "更换云门户绑定邮箱";
            case EmailVerificationConstants.SCENE_SUBSCRIBE -> "订阅天气邮件";
            case EmailVerificationConstants.SCENE_BIND_EMAIL -> "绑定云门户邮箱（含微信注册/账号恢复）";
            case EmailVerificationConstants.SCENE_UNBIND_WECHAT -> "解绑云门户微信";
            default -> "验证身份";
        };
        String html = "<div style=\"font-family:Inter,-apple-system,BlinkMacSystemFont,'Segoe UI',sans-serif;color:#1f2937;line-height:1.7\">"
                + "<h2 style=\"margin:0 0 16px;color:#245f9e\">云门户身份验证</h2>"
                + "<p>你正在" + purpose + "，本次验证码为：</p>"
                + "<p style=\"font-size:30px;font-weight:700;letter-spacing:8px;color:#4A90D9\">" + code + "</p>"
                + "<p>验证码 5 分钟内有效且仅可使用一次。若非本人操作，请忽略此邮件。</p>"
                + returnLink(normalizedScene, portalOrigin)
                + "</div>";
        mailUtils.sendHtmlMail(email, "云门户验证码", html);
        return R.ok();
    }
}
