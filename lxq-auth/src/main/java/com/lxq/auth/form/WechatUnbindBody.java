package com.lxq.auth.form;

import io.swagger.v3.oas.annotations.media.Schema;

/** 解绑微信：需密码或绑定邮箱验证码任一完成身份验证（场景 UNBIND_WECHAT）。 */
@Schema(description = "解绑微信请求")
public class WechatUnbindBody
{
    @Schema(description = "绑定记录ID", requiredMode = Schema.RequiredMode.REQUIRED)
    private Long id;

    @Schema(description = "账号密码（与邮箱验证码二选一）", format = "password",
            accessMode = Schema.AccessMode.WRITE_ONLY)
    private String password;

    @Schema(description = "绑定邮箱6位验证码（与密码二选一，发送前缀同 UNBIND_WECHAT 场景）", example = "123456")
    private String emailCode;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }
    public String getEmailCode() { return emailCode; }
    public void setEmailCode(String emailCode) { this.emailCode = emailCode; }
}
