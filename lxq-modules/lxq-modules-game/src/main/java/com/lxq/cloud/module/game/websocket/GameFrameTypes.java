package com.lxq.cloud.module.game.websocket;

/**
 * 游戏 WebSocket 帧类型常量（上行/下行 {type, data} 信封，与 im 的帧协议同构）。
 *
 * <p>上行：heartbeat / game_move / resign / rematch / watch / unwatch / room_message；
 * 下行：ready / heartbeat_ack / invite.received / invite.accepted / invite.rejected /
 * room.updated / game.started / move.made / move.rejected / game.over /
 * opponent.presence / rematch.offered / rematch.started / watch.ack / room.message / error。
 * 观战者（watch）与对局双方收同一套 move.made/game.over/room.message 帧。
 *
 * @author lxq
 */
public final class GameFrameTypes
{
    // ---- 上行 ----
    public static final String HEARTBEAT = "heartbeat";

    public static final String MOVE = "game_move";

    public static final String RESIGN = "resign";

    public static final String REMATCH = "rematch";

    public static final String WATCH = "watch";

    public static final String UNWATCH = "unwatch";

    public static final String ROOM_MESSAGE = "room_message";

    /** 斗地主对局动作（data：roomId/action/bidScore/cards；REST /api/game/ddz/rooms/{id}/action 备用） */
    public static final String DDZ_ACTION = "ddz_action";

    // ---- 下行 ----
    public static final String READY = "ready";

    public static final String HEARTBEAT_ACK = "heartbeat_ack";

    public static final String INVITE_RECEIVED = "invite.received";

    public static final String INVITE_ACCEPTED = "invite.accepted";

    public static final String INVITE_REJECTED = "invite.rejected";

    public static final String ROOM_UPDATED = "room.updated";

    public static final String GAME_STARTED = "game.started";

    public static final String MOVE_MADE = "move.made";

    public static final String MOVE_REJECTED = "move.rejected";

    public static final String GAME_OVER = "game.over";

    public static final String OPPONENT_PRESENCE = "opponent.presence";

    public static final String REMATCH_OFFERED = "rematch.offered";

    public static final String REMATCH_STARTED = "rematch.started";

    /** 观战订阅确认（含实时观战人数，房间页展示） */
    public static final String WATCH_ACK = "watch.ack";

    /** 对局内聊天消息（双方+观战者） */
    public static final String ROOM_MESSAGE_EVENT = "room.message";

    // ---- 斗地主下行（全量快照为主，幂等可重放） ----

    /** 房间全量快照（每次动作后按接收者过滤手牌推全员） */
    public static final String DDZ_STATE = "ddz.state";

    /** 结算明细（倍数拆解+全员亮牌，结果弹窗） */
    public static final String DDZ_OVER = "ddz.over";

    /** 新邀请实时提醒（data：DdzInviteVO） */
    public static final String DDZ_INVITE = "ddz.invite";

    /** 邀请处理结果/房间事件（复用 GameRoomEventVO 结构；房间页与大厅刷新提示） */
    public static final String DDZ_INVITE_HANDLED = "ddz.invite.handled";

    /** 再来一局意愿看板 */
    public static final String DDZ_REMATCH_OFFERED = "ddz.rematch.offered";

    /** 再来一局已建新房（前端跳转新房间） */
    public static final String DDZ_REMATCH_STARTED = "ddz.rematch.started";

    // ---- 牛马杀下行（按人脱敏全量快照为主，幂等可重放） ----

    /** 牛马杀对局/应答动作（data：roomId/kind=act|reply/…；REST /api/game/nms/** 备用） */
    public static final String NMS_ACTION = "nms_action";

    /** 房间/对局全量快照（每次动作后按接收者脱敏推全员） */
    public static final String NMS_STATE = "nms.state";

    /** 终局明细（全员亮身份，结果弹窗） */
    public static final String NMS_OVER = "nms.over";

    /** 新邀请实时提醒（data：NmsInviteVO） */
    public static final String NMS_INVITE = "nms.invite";

    /** 房间事件（入座/离座/解散/流局/机器人增减） */
    public static final String NMS_ROOM_EVENT = "nms.room.event";

    /** 再来一局意愿看板 */
    public static final String NMS_REMATCH_OFFERED = "nms.rematch.offered";

    /** 再来一局已建新房（前端跳转新房间） */
    public static final String NMS_REMATCH_STARTED = "nms.rematch.started";

    // ---- 红中麻将下行（按人脱敏全量快照为主，幂等可重放） ----

    /** 麻将动作（data：roomId/action=DISCARD|HU|GANG|PENG|PASS/tile/gangKind；REST /api/game/mahjong/** 备用） */
    public static final String MAHJONG_ACTION = "mahjong_action";

    /** 房间/对局全量快照（每次动作后按接收者脱敏推全员） */
    public static final String MAHJONG_STATE = "mahjong.state";

    /** 终局明细（番型拆解 + 四家亮牌，结果弹窗） */
    public static final String MAHJONG_OVER = "mahjong.over";

    /** 新邀请实时提醒（data：MahjongInviteVO） */
    public static final String MAHJONG_INVITE = "mahjong.invite";

    /** 房间事件（入座/离座/准备/解散/流局/机器人增减） */
    public static final String MAHJONG_ROOM_EVENT = "mahjong.room.event";

    /** 再来一局意愿看板 */
    public static final String MAHJONG_REMATCH_OFFERED = "mahjong.rematch.offered";

    /** 再来一局已建新房（前端跳转新房间） */
    public static final String MAHJONG_REMATCH_STARTED = "mahjong.rematch.started";

    // ---- 狼人杀下行（按人脱敏全量快照为主,幂等可重放） ----

    /** 狼人杀对局动作（data：roomId/action=GUARD|WOLF_KILL|WOLF_CHAT|SEER_CHECK|SEER_SKIP|
     *  WITCH_SAVE|WITCH_POISON|WITCH_SKIP|SPEECH_DONE|VOTE|VOTE_ABSTAIN|HUNTER_SHOT|HUNTER_SKIP/
     *  target/text；REST /api/game/werewolf/** 备用） */
    public static final String WEREWOLF_ACTION = "werewolf_action";

    /** 房间/对局全量快照（每次动作后按接收者脱敏推全员） */
    public static final String WEREWOLF_STATE = "werewolf.state";

    /** 终局明细（胜方阵营+全员亮身份,结果弹窗） */
    public static final String WEREWOLF_OVER = "werewolf.over";

    /** 新邀请实时提醒（data：WerewolfInviteVO） */
    public static final String WEREWOLF_INVITE = "werewolf.invite";

    /** 房间事件（入座/离座/准备/解散/流局/机器人增减） */
    public static final String WEREWOLF_ROOM_EVENT = "werewolf.room.event";

    /** 再来一局意愿看板 */
    public static final String WEREWOLF_REMATCH_OFFERED = "werewolf.rematch.offered";

    /** 再来一局已建新房（前端跳转新房间） */
    public static final String WEREWOLF_REMATCH_STARTED = "werewolf.rematch.started";

    public static final String ERROR = "error";

    private GameFrameTypes()
    {
    }
}
