package com.lxq.auth.form;

import io.swagger.v3.oas.annotations.media.Schema;

/** 无密码账号可自愿设置登录密码。 */
@Schema(description = "设置密码请求")
public class SetPasswordBody
{
    @Schema(description = "8-20位且同时包含字母和数字的新密码", format = "password",
            accessMode = Schema.AccessMode.WRITE_ONLY, requiredMode = Schema.RequiredMode.REQUIRED)
    private String password;

    @Schema(description = "再次输入密码", format = "password", accessMode = Schema.AccessMode.WRITE_ONLY,
            requiredMode = Schema.RequiredMode.REQUIRED)
    private String confirmPassword;

    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }
    public String getConfirmPassword() { return confirmPassword; }
    public void setConfirmPassword(String confirmPassword) { this.confirmPassword = confirmPassword; }
}
