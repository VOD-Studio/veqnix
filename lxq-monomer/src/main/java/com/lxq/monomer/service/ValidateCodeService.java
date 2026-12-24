package com.lxq.monomer.service;

import java.io.IOException;

import com.lxq.common.core.exception.CaptchaException;
import com.lxq.common.core.web.domain.AjaxResult;

/**
 * 平台验证码处理（原网关 ValidateCodeService 移植：生成 /code 图片、登录校验）。
 *
 * @author lxq
 */
public interface ValidateCodeService
{
    /** 生成验证码 */
    AjaxResult createCaptcha() throws IOException, CaptchaException;

    /** 校验验证码 */
    void checkCaptcha(String key, String value) throws CaptchaException;
}
