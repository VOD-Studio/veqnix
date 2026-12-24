package com.lxq.cloud.module.game.enums;

/**
 * 斗地主房间状态。
 *
 * <p>状态机：WAITING（入座中，满员自动开局）→ BIDDING（叫分轮，全不叫重新发牌回 BIDDING）
 * → PLAYING（地主先出）→ SETTLED（结算固化）；WAITING 可被房主 CANCELED；
 * BIDDING 期成员退出整房 ABORTED（不计战绩）；长期未开局惰性置 EXPIRED。
 *
 * @author lxq
 */
public enum DdzRoomStatus
{
    /** 入座中（大厅可直接加入/邀请入座；满员自动发牌开局） */
    WAITING,

    /** 叫分轮（随机先叫，依次 1/2/3 分或不叫；全不叫重新发牌） */
    BIDDING,

    /** 出牌轮（地主先出，先出完手牌的一方获胜） */
    PLAYING,

    /** 已结算（result/multiplier/座位胜负已固化，战绩已累计） */
    SETTLED,

    /** 房主取消（未开局的房间） */
    CANCELED,

    /** 叫分期成员退出导致的整房流局（不计战绩） */
    ABORTED,

    /** 长期未开局过期（创建超 24h 仍 WAITING，惰性判定） */
    EXPIRED;

    /** 未开局可取消/过期的状态 */
    public static boolean isCancellable(String status)
    {
        return WAITING.name().equals(status);
    }

    /** 对局进行中（叫分或出牌） */
    public static boolean isRunning(String status)
    {
        return BIDDING.name().equals(status) || PLAYING.name().equals(status);
    }

    /** 未结束（进行中或待开局） */
    public static boolean isActive(String status)
    {
        return WAITING.name().equals(status) || isRunning(status);
    }
}
