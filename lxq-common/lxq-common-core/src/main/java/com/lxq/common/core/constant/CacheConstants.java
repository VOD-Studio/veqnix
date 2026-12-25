package com.lxq.common.core.constant;

/**
 * 缓存常量信息
 * 
 * @author lxq
 */
public class CacheConstants
{
    /**
     * 缓存有效期，默认720（分钟）
     */
    public final static long EXPIRATION = 720;

    /**
     * 缓存刷新时间，默认120（分钟）
     */
    public final static long REFRESH_TIME = 120;

    /**
     * 手机 App 登录会话有效期，30 天（分钟）。每天首次使用时续期，连续 30 天未使用才失效
     */
    public final static long APP_EXPIRATION = 30 * 24 * 60;

    /**
     * 手机 App 会话的续期间隔，1 天（分钟）
     */
    public final static long APP_REFRESH_INTERVAL = 24 * 60;

    /**
     * 密码最大错误次数
     */
    public final static int PASSWORD_MAX_RETRY_COUNT = 5;

    /**
     * 密码锁定时间，默认10（分钟）
     */
    public final static long PASSWORD_LOCK_TIME = 10;

    /**
     * 权限缓存前缀
     */
    public final static String LOGIN_TOKEN_KEY = "login_tokens:";

    /**
     * 验证码 redis key
     */
    public static final String CAPTCHA_CODE_KEY = "captcha_codes:";

    /**
     * 参数管理 cache key
     */
    public static final String SYS_CONFIG_KEY = "sys_config:";

    /**
     * 字典管理 cache key
     */
    public static final String SYS_DICT_KEY = "sys_dict:";

    /**
     * 登录账户密码错误次数 redis key
     */
    public static final String PWD_ERR_CNT_KEY = "pwd_err_cnt:";

    /**
     * 登录IP黑名单 cache key
     */
    public static final String SYS_LOGIN_BLACKIPLIST = SYS_CONFIG_KEY + "sys.login.blackIPList";

    /**
     * 微信 OAuth state 缓存前缀（value 为场景 JSON：mode=login/bind + bind 模式发起者 userId，5 分钟一次性）
     */
    public static final String WECHAT_STATE_KEY = "wechat:state:";

    /**
     * 微信一次性登录票据前缀（callback 换发的 access_token 票据，120 秒一次性）
     */
    public static final String WECHAT_TICKET_KEY = "wechat:ticket:";

    /**
     * 微信未绑定用户绑定票据前缀（存微信画像快照，10 分钟一次性，绑定页消费）
     */
    public static final String WECHAT_BIND_TICKET_KEY = "wechat:bind-ticket:";

    /**
     * 微信匿名端点 IP 限流计数前缀（callback/ticket/bind 等，10 次/分钟）
     */
    public static final String WECHAT_RATE_LIMIT_KEY = "wechat:rate:";
}
