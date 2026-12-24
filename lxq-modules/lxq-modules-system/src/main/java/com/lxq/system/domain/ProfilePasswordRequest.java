package com.lxq.system.domain;

import io.swagger.v3.oas.annotations.media.Schema;

/** 当前用户修改密码请求。 */
@Schema(description = "当前用户修改密码请求")
public class ProfilePasswordRequest
{
    @Schema(description = "当前密码", format = "password", accessMode = Schema.AccessMode.WRITE_ONLY,
            requiredMode = Schema.RequiredMode.REQUIRED)
    private String oldPassword;

    @Schema(description = "8-20位且同时包含字母和数字的新密码（不要求大小写混合）", format = "password",
            accessMode = Schema.AccessMode.WRITE_ONLY, requiredMode = Schema.RequiredMode.REQUIRED)
    private String newPassword;

    @Schema(description = "再次输入新密码", format = "password", accessMode = Schema.AccessMode.WRITE_ONLY,
            requiredMode = Schema.RequiredMode.REQUIRED)
    private String confirmPassword;

    public String getOldPassword() { return oldPassword; }
    public void setOldPassword(String oldPassword) { this.oldPassword = oldPassword; }
    public String getNewPassword() { return newPassword; }
    public void setNewPassword(String newPassword) { this.newPassword = newPassword; }
    public String getConfirmPassword() { return confirmPassword; }
    public void setConfirmPassword(String confirmPassword) { this.confirmPassword = confirmPassword; }
}
