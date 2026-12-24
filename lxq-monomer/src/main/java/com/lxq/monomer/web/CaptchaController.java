package com.lxq.monomer.web;

import java.io.IOException;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import com.lxq.common.core.exception.CaptchaException;
import com.lxq.common.core.web.domain.AjaxResult;
import com.lxq.monomer.service.ValidateCodeService;

/**
 * 平台验证码端点 GET /code（原网关 RouterFunctionConfiguration + ValidateCodeHandler 的 servlet 版）。
 * 路径 /code 与前端 getCodeImg()（/code）一致；在白名单 security.ignore.whites 中放行。
 *
 * @author lxq
 */
@RestController("platformCaptchaController")
public class CaptchaController
{
    @Autowired
    private ValidateCodeService validateCodeService;

    @GetMapping("/code")
    public AjaxResult getCode() throws IOException, CaptchaException
    {
        return validateCodeService.createCaptcha();
    }
}
