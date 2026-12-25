package com.lxq.cloud.module.im.bot.vo;

import lombok.Data;

/**
 * 门户 / App 登录用户可见的全局机器人公开信息摘要。
 */
@Data
public class GlobalBotInfoVO
{
    private Long botUserId;

    private String botUserName;

    private String botName;

    private String botAvatar;

    private String signature;

    private String personality;

    private String welcomeMessage;

    private boolean enabled;

    private boolean privateChatEnabled;

    private boolean groupChatEnabled;

    private boolean styleMirrorEnabled;

    private String mirrorIntensity;
}
