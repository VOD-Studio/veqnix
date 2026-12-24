package com.lxq.auth.form;

import io.swagger.v3.oas.annotations.media.Schema;

/** 邮箱验证码重置密码请求。 */
@Schema(description = "找回密码请求")
public class ResetPasswordBody
{
    @Schema(description = "已绑定账号的邮箱", example = "user@example.com", requiredMode = Schema.RequiredMode.REQUIRED)
    private String email;
    @Schema(description = "6位一次性验证码", example = "123456", requiredMode = Schema.RequiredMode.REQUIRED)
    private String code;
    @Schema(description = "8-20位且同时包含字母和数字的新密码（不要求大小写混合）", format = "password",
            accessMode = Schema.AccessMode.WRITE_ONLY, requiredMode = Schema.RequiredMode.REQUIRED)
    private String password;
    @Schema(description = "再次输入新密码", format = "password", accessMode = Schema.AccessMode.WRITE_ONLY,
            requiredMode = Schema.RequiredMode.REQUIRED)
    private String confirmPassword;

    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }
    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }
    public String getConfirmPassword() { return confirmPassword; }
    public void setConfirmPassword(String confirmPassword) { this.confirmPassword = confirmPassword; }
}
