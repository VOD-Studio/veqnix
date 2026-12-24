package com.lxq.system.domain;

import io.swagger.v3.oas.annotations.media.Schema;

/** 当前用户更换绑定邮箱请求。 */
@Schema(description = "当前用户更换绑定邮箱请求")
public class ProfileEmailRequest
{
    @Schema(description = "待绑定的新邮箱", example = "user@example.com", requiredMode = Schema.RequiredMode.REQUIRED)
    private String email;

    @Schema(description = "发送到新邮箱的6位一次性验证码", example = "123456", requiredMode = Schema.RequiredMode.REQUIRED)
    private String emailCode;

    public String getEmail()
    {
        return email;
    }

    public void setEmail(String email)
    {
        this.email = email;
    }

    public String getEmailCode()
    {
        return emailCode;
    }

    public void setEmailCode(String emailCode)
    {
        this.emailCode = emailCode;
    }
}
