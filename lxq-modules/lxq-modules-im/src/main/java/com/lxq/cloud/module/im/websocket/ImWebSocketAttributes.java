package com.lxq.cloud.module.im.websocket;

/**
 * WebSocket 会话属性名。
 *
 * @author lxq
 */
public final class ImWebSocketAttributes
{
    public static final String USER_ID = "imUserId";

    public static final String USER_NAME = "imUserName";

    /** 握手时 JWT 里的 user_key，用于复核登录会话是否仍有效 */
    public static final String USER_KEY = "imUserKey";

    /** 设备短令牌到期后重新握手，保留设备授权。 */
    public static final String ACCESS_EXPIRES = "accessExpires";

    private ImWebSocketAttributes()
    {
    }
}
