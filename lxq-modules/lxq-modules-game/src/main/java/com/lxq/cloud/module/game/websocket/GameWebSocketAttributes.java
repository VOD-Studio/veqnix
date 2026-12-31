package com.lxq.cloud.module.game.websocket;

/**
 * 游戏 WebSocket 会话属性名。
 *
 * @author lxq
 */
public final class GameWebSocketAttributes
{
    public static final String USER_ID = "gameUserId";

    public static final String USER_NAME = "gameUserName";

    /** 握手时 JWT 里的 user_key，用于复核登录会话是否仍有效 */
    public static final String USER_KEY = "gameUserKey";

    /** 设备短令牌到期后重新握手，保留设备授权。 */
    public static final String ACCESS_EXPIRES = "accessExpires";

    private GameWebSocketAttributes()
    {
    }
}
