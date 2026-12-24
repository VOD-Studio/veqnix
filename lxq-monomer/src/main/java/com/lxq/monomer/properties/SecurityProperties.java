package com.lxq.monomer.properties;

import java.util.ArrayList;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 平台鉴权配置（原网关 security.* 配置：白名单 / 验证码 / XSS）。
 *
 * @author lxq
 */
@Component
@ConfigurationProperties(prefix = "security")
public class SecurityProperties
{
    /** 放行白名单（不校验 token） */
    private Ignore ignore = new Ignore();

    /** 验证码开关 */
    private Captcha captcha = new Captcha();

    /** XSS 过滤开关 */
    private Xss xss = new Xss();

    public Ignore getIgnore()
    {
        return ignore;
    }

    public void setIgnore(Ignore ignore)
    {
        this.ignore = ignore;
    }

    public Captcha getCaptcha()
    {
        return captcha;
    }

    public void setCaptcha(Captcha captcha)
    {
        this.captcha = captcha;
    }

    public Xss getXss()
    {
        return xss;
    }

    public void setXss(Xss xss)
    {
        this.xss = xss;
    }

    public static class Ignore
    {
        private List<String> whites = new ArrayList<>();

        public List<String> getWhites()
        {
            return whites;
        }

        public void setWhites(List<String> whites)
        {
            this.whites = whites;
        }
    }

    public static class Captcha
    {
        private Boolean enabled = false;

        /** 验证码类型（math 数组计算 char 字符） */
        private String type = "math";

        public Boolean getEnabled()
        {
            return enabled;
        }

        public void setEnabled(Boolean enabled)
        {
            this.enabled = enabled;
        }

        public String getType()
        {
            return type;
        }

        public void setType(String type)
        {
            this.type = type;
        }
    }

    public static class Xss
    {
        private Boolean enabled = false;

        private List<String> excludeUrls = new ArrayList<>();

        public Boolean getEnabled()
        {
            return enabled;
        }

        public void setEnabled(Boolean enabled)
        {
            this.enabled = enabled;
        }

        public List<String> getExcludeUrls()
        {
            return excludeUrls;
        }

        public void setExcludeUrls(List<String> excludeUrls)
        {
            this.excludeUrls = excludeUrls;
        }
    }
}
