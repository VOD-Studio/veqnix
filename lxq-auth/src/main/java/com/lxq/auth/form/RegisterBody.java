package com.lxq.auth.form;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 用户注册对象
 * 
 * @author lxq
 */
@Schema(description = "邮箱验证注册请求")
public class RegisterBody extends LoginBody
{
    @Schema(description = "再次输入密码", format = "password", accessMode = Schema.AccessMode.WRITE_ONLY,
            requiredMode = Schema.RequiredMode.REQUIRED)
    private String confirmPassword;
    @Schema(description = "唯一绑定邮箱", example = "user@example.com", requiredMode = Schema.RequiredMode.REQUIRED)
    private String email;
    @Schema(description = "真实姓名", requiredMode = Schema.RequiredMode.REQUIRED)
    private String realName;
    @Schema(description = "可选大陆手机号", example = "13800138000")
    private String phone;
    @Schema(description = "注册邮箱收到的6位一次性验证码", example = "123456",
            requiredMode = Schema.RequiredMode.REQUIRED)
    private String code;

    public String getConfirmPassword() { return confirmPassword; }
    public void setConfirmPassword(String confirmPassword) { this.confirmPassword = confirmPassword; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public String getRealName() { return realName; }
    public void setRealName(String realName) { this.realName = realName; }
    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }
    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }

}
