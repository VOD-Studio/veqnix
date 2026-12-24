package com.lxq.auth.form;

import io.swagger.v3.oas.annotations.media.Schema;

/** 请求发送邮箱验证码。 */
@Schema(description = "统一邮箱验证码发送请求")
public class EmailCodeBody
{
    @Schema(description = "接收验证码的邮箱", example = "user@example.com", requiredMode = Schema.RequiredMode.REQUIRED)
    private String email;
    @Schema(description = "REGISTER / RESET_PASSWORD / CHANGE_PASSWORD / CHANGE_EMAIL",
            requiredMode = Schema.RequiredMode.REQUIRED)
    private String scene;

    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public String getScene() { return scene; }
    public void setScene(String scene) { this.scene = scene; }
}
