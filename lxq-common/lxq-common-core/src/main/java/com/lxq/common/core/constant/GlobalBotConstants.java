package com.lxq.common.core.constant;

/**
 * 全站全局智能机器人内置账号常量（全模块共享，避免循环依赖）。
 */
public final class GlobalBotConstants
{
    /** 全局机器人固定登录账号名（sys_user.user_name），禁止登录与删除。 */
    public static final String BOT_USER_NAME = "lxq_global_bot";

    /** 全局机器人用户类型标识（sys_user.user_type；普通用户为 '00'）。 */
    public static final String BOT_USER_TYPE = "01";

    /** 默认昵称。 */
    public static final String DEFAULT_BOT_NAME = "云小助";

    private GlobalBotConstants()
    {
    }

    public static boolean isBotUserName(String userName)
    {
        return userName != null && BOT_USER_NAME.equalsIgnoreCase(userName.trim());
    }
}
