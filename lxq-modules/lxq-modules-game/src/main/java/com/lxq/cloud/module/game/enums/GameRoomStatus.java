package com.lxq.cloud.module.game.enums;

/**
 * 对局房间状态。
 *
 * <p>状态机：WAITING（建房待邀请）→ INVITING（已发邀请待响应）→ PLAYING（接受邀请即自动开局）
 * → FINISHED（终局）；WAITING/INVITING 可被房主 CANCELED；长期无人响应惰性置 EXPIRED。
 * DB 存 code 字符串（game_room.status），扩展新状态无需改列。
 *
 * @author lxq
 */
public enum GameRoomStatus
{
    /** 建房成功，等待发起邀请 */
    WAITING,

    /** 已发出邀请，等待对方响应（同房间同一时刻仅一个待响应邀请） */
    INVITING,

    /** 对局进行中（接受邀请即自动开局，房主执黑先行） */
    PLAYING,

    /** 终局（胜负/平局/认输/断线判负，result 与 final_board 已固化） */
    FINISHED,

    /** 房主取消（未开局的房间） */
    CANCELED,

    /** 长期无人响应过期（建房超 24h 仍 WAITING/INVITING，访问相关列表时惰性判定） */
    EXPIRED;

    /** 未开局可取消/过期的状态 */
    public static boolean isCancellable(String status)
    {
        return WAITING.name().equals(status) || INVITING.name().equals(status);
    }

    /** 进行中 */
    public static boolean isPlaying(String status)
    {
        return PLAYING.name().equals(status);
    }
}
