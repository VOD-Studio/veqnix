package com.lxq.cloud.module.game.enums;

/**
 * 对局结果（终局原因）。
 *
 * <p>命名以颜色开头便于后台直读；TIMEOUT 语义为断线判负（对方 game WS 全端断开超阈值，
 * 己方申请判胜，服务端按 Redis 离线时间戳校验）。DB 存 code 字符串（game_room.result）。
 *
 * @author lxq
 */
public enum GameResult
{
    /** 黑方五连获胜 */
    BLACK_WIN,

    /** 白方五连获胜 */
    WHITE_WIN,

    /** 棋盘下满无胜负（225 步） */
    DRAW,

    /** 黑方认输（白胜） */
    BLACK_RESIGN,

    /** 白方认输（黑胜） */
    WHITE_RESIGN,

    /** 黑方断线超时判负（白胜） */
    BLACK_TIMEOUT,

    /** 白方断线超时判负（黑胜） */
    WHITE_TIMEOUT,

    /** 异常流局（预留：账号注销等异常场景） */
    ABORTED;

    /** 该结果下的胜者颜色（1 黑 2 白；平局/流局返回 0） */
    public int winnerColor()
    {
        return switch (this)
        {
            case BLACK_WIN, WHITE_RESIGN, WHITE_TIMEOUT -> GameRuleColors.BLACK;
            case WHITE_WIN, BLACK_RESIGN, BLACK_TIMEOUT -> GameRuleColors.WHITE;
            default -> 0;
        };
    }

    public String label()
    {
        return switch (this)
        {
            case BLACK_WIN -> "黑方获胜";
            case WHITE_WIN -> "白方获胜";
            case DRAW -> "平局";
            case BLACK_RESIGN -> "黑方认输";
            case WHITE_RESIGN -> "白方认输";
            case BLACK_TIMEOUT -> "黑方断线判负";
            case WHITE_TIMEOUT -> "白方断线判负";
            case ABORTED -> "流局";
        };
    }
}
