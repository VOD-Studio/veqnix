package com.lxq.common.core.constant;

/**
 * Token的Key常量
 * 
 * @author lxq
 */
public class TokenConstants
{
    /**
     * 令牌前缀
     */
    public static final String PREFIX = "Bearer ";

    /**
     * 令牌签名密钥环境变量名（生产环境必须配置强随机值）
     */
    public static final String SECRET_ENV_KEY = "JWT_SECRET";

}
