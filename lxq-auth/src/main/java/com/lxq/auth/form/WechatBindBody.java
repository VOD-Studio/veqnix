package com.lxq.auth.form;

import io.swagger.v3.oas.annotations.media.Schema;

/** 微信未绑定用户完成绑定（匿名，ticket 即微信授权凭证）。 */
@Schema(description = "微信绑定请求")
public class WechatBindBody
{
    /** 绑定方式：EXISTING=绑定已有账号（用户名+密码）；NEW=注册新账号（邮箱+验证码）。 */
    public static final String MODE_EXISTING = "EXISTING";
    public static final String MODE_NEW = "NEW";

    @Schema(description = "微信回调颁发的一次性绑定票据", requiredMode = Schema.RequiredMode.REQUIRED)
    private String ticket;

    @Schema(description = "绑定方式（EXISTING 绑定已有账号 / NEW 注册新账号）",
            example = "NEW", requiredMode = Schema.RequiredMode.REQUIRED)
    private String mode;

    @Schema(description = "已有账号登录名（mode=EXISTING 必填）")
    private String username;

    @Schema(description = "已有账号密码（mode=EXISTING 必填）", format = "password",
            accessMode = Schema.AccessMode.WRITE_ONLY)
    private String password;

    @Schema(description = "新账号邮箱（mode=NEW 必填）", example = "user@example.com")
    private String email;

    @Schema(description = "邮箱6位一次性验证码（场景 BIND_EMAIL，mode=NEW 必填）", example = "123456")
    private String code;

    public String getTicket() { return ticket; }
    public void setTicket(String ticket) { this.ticket = ticket; }
    public String getMode() { return mode; }
    public void setMode(String mode) { this.mode = mode; }
    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }
}
