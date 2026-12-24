package com.lxq.auth.form;

import io.swagger.v3.oas.annotations.media.Schema;

/** 登录态绑定/换绑邮箱（强制绑定邮箱链路）。 */
@Schema(description = "绑定邮箱请求")
public class BindEmailBody
{
    @Schema(description = "待绑定邮箱", example = "user@example.com", requiredMode = Schema.RequiredMode.REQUIRED)
    private String email;

    @Schema(description = "6位一次性验证码（场景 BIND_EMAIL）", example = "123456",
            requiredMode = Schema.RequiredMode.REQUIRED)
    private String code;

    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }
}
