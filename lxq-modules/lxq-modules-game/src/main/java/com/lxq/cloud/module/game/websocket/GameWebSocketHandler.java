package com.lxq.cloud.module.game.websocket;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.game.dto.WsMoveRequest;
import com.lxq.cloud.module.game.dto.WsRoomActionRequest;
import com.lxq.cloud.module.game.entity.GameRoom;
import com.lxq.cloud.module.game.mapper.GameRoomMapper;
import com.lxq.cloud.module.game.service.GamePresenceService;
import com.lxq.cloud.module.game.service.GamePushService;
import com.lxq.cloud.module.game.service.GameRoomService;
import com.lxq.cloud.module.game.vo.GameMoveOutcomeVO;
import com.lxq.cloud.module.game.vo.GameOverVO;
import com.lxq.cloud.module.game.vo.GamePresenceVO;
import com.lxq.cloud.module.game.vo.GameRematchVO;
import com.lxq.common.core.exception.ServiceException;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.SubProtocolCapable;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.io.IOException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 游戏 WebSocket 处理器（实时对战主通道：落子/认输/再来一局 + 心跳与在线状态）。
 *
 * <p>与 im 的 ImWebSocketHandler 同构；区别：落子失败回 move.rejected 帧（仅发起者本人，
 * game 无 pending 消息误伤问题，可直接提示）；上下线只向对局对手推 presence，
 * 离线时间戳落 Redis 供"断线判胜"权威校验。
 *
 * @author lxq
 */
@Component
@RequiredArgsConstructor
public class GameWebSocketHandler extends TextWebSocketHandler implements SubProtocolCapable
{
    private static final Logger log = LoggerFactory.getLogger(GameWebSocketHandler.class);

    private static final int MAX_SOCKET_PAYLOAD = 4096;

    /** 会话空闲回收阈值（毫秒），与清扫器对齐 */
    private static final long IDLE_TIMEOUT_MS = 90_000;

    private final ObjectMapper objectMapper;

    private final GameSessionRegistry sessionRegistry;

    private final GamePresenceService presenceService;

    private final GamePushService pushService;

    private final GameRoomService roomService;

    private final GameRoomMapper roomMapper;

    private final com.lxq.cloud.module.game.service.DdzRealtimeService ddzRealtimeService;

    private final com.lxq.cloud.module.game.service.NmsRealtimeService nmsRealtimeService;

    private final com.lxq.cloud.module.game.service.MahjongRealtimeService mahjongRealtimeService;
    private final com.lxq.cloud.module.game.service.WerewolfRealtimeService werewolfRealtimeService;

    private final com.lxq.common.security.service.TokenService tokenService;

    /** 登录会话已被删除（退出登录/重置密码踢下线）时的关闭码；4000/4001 已被前端用作心跳超时/认证响应超时 */
    static final CloseStatus SESSION_REVOKED = new CloseStatus(4003, "登录已失效");


    @Override
    public List<String> getSubProtocols()
    {
        return List.of(GameHandshakeInterceptor.SUB_PROTOCOL);
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws IOException
    {
        Long userId = userId(session);
        applyIdleTimeout(session);
        presenceService.markOnline(userId);
        sessionRegistry.add(userId, session);
        // 握手与登记之间可能发生改密，登记后再校验才能覆盖这段时间。
        if (closeIfSessionRevoked(session))
        {
            return;
        }
        sessionRegistry.sendToSession(session, GameFrameTypes.READY,
                Map.of("userId", userId, "serverTime", LocalDateTime.now().toString()));
        broadcastPresenceToOpponents(userId, true, null);
        log.info("游戏 WebSocket 已连接，userId={}，sessionId={}", userId, session.getId());
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws Exception
    {
        sessionRegistry.markActive(session.getId());
        if (message.getPayloadLength() > MAX_SOCKET_PAYLOAD)
        {
            session.close(CloseStatus.POLICY_VIOLATION.withReason("消息体过大"));
            return;
        }
        if (closeIfSessionRevoked(session))
        {
            return;
        }
        Long userId = userId(session);
        try
        {
            JsonNode root = objectMapper.readTree(message.getPayload());
            String type = root.path("type").asText("");
            switch (type)
            {
                case GameFrameTypes.HEARTBEAT -> heartbeat(session);
                case GameFrameTypes.MOVE -> handleMove(userId, root.path("data"));
                case GameFrameTypes.RESIGN -> handleResign(userId, root.path("data"));
                case GameFrameTypes.REMATCH -> handleRematch(userId, root.path("data"));
                case GameFrameTypes.WATCH -> handleWatch(session, root.path("data"));
                case GameFrameTypes.UNWATCH -> handleUnwatch(session, root.path("data"));
                case GameFrameTypes.ROOM_MESSAGE -> handleRoomMessage(userId, root.path("data"));
                case GameFrameTypes.DDZ_ACTION -> handleDdzAction(userId, root.path("data"));
                case GameFrameTypes.NMS_ACTION -> handleNmsAction(userId, root.path("data"));
                case GameFrameTypes.MAHJONG_ACTION -> handleMahjongAction(userId, root.path("data"));
                case GameFrameTypes.WEREWOLF_ACTION -> handleWerewolfAction(userId, root.path("data"));
                default -> sessionRegistry.sendToSession(session, GameFrameTypes.ERROR,
                        Map.of("code", 400, "message", "不支持的消息类型"));
            }
        }
        catch (ServiceException exception)
        {
            // 业务校验失败：落子/斗地主/牛马杀/麻将动作走专用 move.rejected（可绑定房间提示），其余回通用 error
            String frameType = safeType(message.getPayload());
            if (GameFrameTypes.MOVE.equals(frameType) || GameFrameTypes.DDZ_ACTION.equals(frameType)
                    || GameFrameTypes.NMS_ACTION.equals(frameType) || GameFrameTypes.MAHJONG_ACTION.equals(frameType)
                    || GameFrameTypes.WEREWOLF_ACTION.equals(frameType))
            {
                Long roomId = extractRoomId(message.getPayload());
                pushService.pushMoveRejected(userId, roomId == null ? 0L : roomId, exception.getMessage());
            }
            else
            {
                sessionRegistry.sendToSession(session, GameFrameTypes.ERROR,
                        Map.of("code", 400, "message", exception.getMessage()));
            }
        }
        catch (com.fasterxml.jackson.core.JsonProcessingException exception)
        {
            sessionRegistry.sendToSession(session, GameFrameTypes.ERROR,
                    Map.of("code", 400, "message", "WebSocket 消息格式不正确"));
        }
        catch (RuntimeException exception)
        {
            log.error("处理游戏 WebSocket 消息失败，userId={}，type={}", userId,
                    safeType(message.getPayload()));
            sessionRegistry.sendToSession(session, GameFrameTypes.ERROR,
                    Map.of("code", 500, "message", "操作处理失败，请稍后重试"));
        }
    }

    private boolean closeIfSessionRevoked(WebSocketSession session) throws IOException
    {
        Object expires = session.getAttributes().get(GameWebSocketAttributes.ACCESS_EXPIRES);
        if (expires instanceof Long deadline && System.currentTimeMillis() >= deadline)
        {
            if (session.isOpen()) session.close(new CloseStatus(4001, "请重新握手"));
            return true;
        }
        Object userKey = session.getAttributes().get(GameWebSocketAttributes.USER_KEY);
        if (userKey instanceof String key && !tokenService.isSessionAlive(key))
        {
            if (session.isOpen())
            {
                session.close(SESSION_REVOKED);
            }
            return true;
        }
        return false;
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) throws Exception
    {
        log.warn("游戏 WebSocket 传输异常，sessionId={}，reason={}",
                session.getId(), String.valueOf(exception));
        if (session.isOpen())
        {
            session.close(CloseStatus.SERVER_ERROR);
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status)
    {
        Long userId = userId(session);
        sessionRegistry.remove(userId, session.getId());
        if (!sessionRegistry.isOnline(userId))
        {
            long since = presenceService.markOffline(userId);
            broadcastPresenceToOpponents(userId, false,
                    LocalDateTime.ofInstant(Instant.ofEpochMilli(since), ZoneId.systemDefault()));
        }
        log.info("游戏 WebSocket 已断开，userId={}，sessionId={}，code={}",
                userId, session.getId(), status.getCode());
    }

    private void heartbeat(WebSocketSession session)
    {
        sessionRegistry.sendToSession(session, GameFrameTypes.HEARTBEAT_ACK,
                Map.of("serverTime", LocalDateTime.now().toString()));
    }

    private void handleMove(Long userId, JsonNode data)
            throws com.fasterxml.jackson.core.JsonProcessingException
    {
        WsMoveRequest request = objectMapper.treeToValue(data, WsMoveRequest.class);
        if (request.getRoomId() == null || request.getRoomId() <= 0)
        {
            throw new ServiceException("房间ID不合法");
        }
        GameMoveOutcomeVO outcome = roomService.move(userId, request.getRoomId(), request.getX(), request.getY());
        pushService.pushMoveOutcome(outcome.getMade().getBlackPlayerId(),
                outcome.getMade().getWhitePlayerId(), outcome);
    }

    private void handleResign(Long userId, JsonNode data)
            throws com.fasterxml.jackson.core.JsonProcessingException
    {
        WsRoomActionRequest request = objectMapper.treeToValue(data, WsRoomActionRequest.class);
        if (request.getRoomId() == null || request.getRoomId() <= 0)
        {
            throw new ServiceException("房间ID不合法");
        }
        GameOverVO over = roomService.resign(userId, request.getRoomId());
        GameMoveOutcomeVO outcome = new GameMoveOutcomeVO();
        outcome.setOver(over);
        pushService.pushMoveOutcome(over.getBlackPlayerId(), over.getWhitePlayerId(), outcome);
    }

    private void handleRematch(Long userId, JsonNode data)
            throws com.fasterxml.jackson.core.JsonProcessingException
    {
        WsRoomActionRequest request = objectMapper.treeToValue(data, WsRoomActionRequest.class);
        if (request.getRoomId() == null || request.getRoomId() <= 0)
        {
            throw new ServiceException("房间ID不合法");
        }
        GameRematchVO rematch = roomService.rematch(userId, request.getRoomId());
        pushService.pushRematch(List.of(rematch.getBlackPlayerId(), rematch.getWhitePlayerId()),
                rematch, rematch.getNewRoomId() != null);
    }

    /** 观战订阅：房间可观摩（PLAYING/FINISHED）即挂到该房间的帧广播组；订阅/退订都向
     *  全房间（双方+观战者）广播最新人数，前端据此刷新左栏观战名单 */
    private void handleWatch(WebSocketSession session, JsonNode data)
            throws com.fasterxml.jackson.core.JsonProcessingException
    {
        WsRoomActionRequest request = objectMapper.treeToValue(data, WsRoomActionRequest.class);
        Long roomId = request.getRoomId();
        if (roomId == null || roomId <= 0 || !roomService.watchable(roomId))
        {
            throw new ServiceException("该对局不可观战");
        }
        sessionRegistry.addWatcher(roomId, session.getId());
        int count = sessionRegistry.watcherCount(roomId);
        pushService.pushWatchAck(session, roomId, count);
        GameRoom room = roomMapper.selectById(roomId);
        if (room != null)
        {
            pushService.broadcastWatcherCount(room.getBlackPlayerId(), room.getWhitePlayerId(), roomId, count);
        }
    }

    private void handleUnwatch(WebSocketSession session, JsonNode data)
            throws com.fasterxml.jackson.core.JsonProcessingException
    {
        WsRoomActionRequest request = objectMapper.treeToValue(data, WsRoomActionRequest.class);
        if (request.getRoomId() == null || request.getRoomId() <= 0)
        {
            return;
        }
        Long roomId = request.getRoomId();
        sessionRegistry.removeWatcher(roomId, session.getId());
        GameRoom room = roomMapper.selectById(roomId);
        if (room != null)
        {
            pushService.broadcastWatcherCount(room.getBlackPlayerId(), room.getWhitePlayerId(),
                    roomId, sessionRegistry.watcherCount(roomId));
        }
    }

    /** 对局内聊天（REST/WS 双入口共用 service；消息推双方+观战者） */
    private void handleRoomMessage(Long userId, JsonNode data)
            throws com.fasterxml.jackson.core.JsonProcessingException
    {
        com.lxq.cloud.module.game.dto.WsRoomMessageRequest request =
                objectMapper.treeToValue(data, com.lxq.cloud.module.game.dto.WsRoomMessageRequest.class);
        if (request.getRoomId() == null || request.getRoomId() <= 0
                || request.getContent() == null || request.getContent().isBlank())
        {
            throw new ServiceException("消息内容不能为空");
        }
        com.lxq.cloud.module.game.vo.GameRoomMessageVO message =
                roomService.sendRoomMessage(userId, request.getRoomId(), request.getContent());
        GameRoom room = roomMapper.selectById(request.getRoomId());
        if (message != null && room != null)
        {
            pushService.pushRoomMessage(room.getBlackPlayerId(), room.getWhitePlayerId(), message);
        }
    }

    /** 斗地主动作（REST/WS 双入口共用 DdzRealtimeService 编排：事务提交后统一推快照/结算/重挂超时定时器） */
    private void handleDdzAction(Long userId, JsonNode data)
            throws com.fasterxml.jackson.core.JsonProcessingException
    {
        com.lxq.cloud.module.game.dto.WsDdzActionRequest request =
                objectMapper.treeToValue(data, com.lxq.cloud.module.game.dto.WsDdzActionRequest.class);
        if (request.getRoomId() == null || request.getRoomId() <= 0)
        {
            throw new ServiceException("房间ID不合法");
        }
        com.lxq.cloud.module.game.dto.DdzActionRequest action = new com.lxq.cloud.module.game.dto.DdzActionRequest();
        action.setAction(request.getAction());
        action.setBidScore(request.getBidScore());
        action.setCards(request.getCards());
        ddzRealtimeService.act(userId, request.getRoomId(), action);
    }

    /** 牛马杀动作/应答（nms_action 帧；REST /api/game/nms/** 备用；NmsRealtimeService 编排推送） */
    private void handleNmsAction(Long userId, JsonNode data)
            throws com.fasterxml.jackson.core.JsonProcessingException
    {
        com.lxq.cloud.module.game.dto.WsNmsActionRequest request =
                objectMapper.treeToValue(data, com.lxq.cloud.module.game.dto.WsNmsActionRequest.class);
        if (request.getRoomId() == null || request.getRoomId() <= 0)
        {
            throw new ServiceException("房间ID不合法");
        }
        if ("reply".equals(request.getKind()))
        {
            com.lxq.cloud.module.game.dto.NmsReplyRequest reply =
                    new com.lxq.cloud.module.game.dto.NmsReplyRequest();
            reply.setChoice(request.getChoice());
            reply.setCardUids(request.getCardUids());
            reply.setPayloadSeat(request.getPayloadSeat());
            reply.setSkillCode(request.getSkillCode());
            reply.setSlot(request.getSlot());
            nmsRealtimeService.reply(userId, request.getRoomId(), reply);
            return;
        }
        com.lxq.cloud.module.game.dto.NmsActionRequest action =
                new com.lxq.cloud.module.game.dto.NmsActionRequest();
        action.setAction(request.getAction());
        action.setCardUids(request.getCardUids());
        action.setTargetSeat(request.getTargetSeat());
        action.setTargetSeatB(request.getTargetSeatB());
        action.setSkillCode(request.getSkillCode());
        action.setSlot(request.getSlot());
        action.setMoney(request.getMoney());
        nmsRealtimeService.act(userId, request.getRoomId(), action);
    }

    /** 麻将动作（mahjong_action 帧；REST /api/game/mahjong/rooms/{id}/action 备用；MahjongRealtimeService 编排推送） */
    private void handleMahjongAction(Long userId, JsonNode data)
            throws com.fasterxml.jackson.core.JsonProcessingException
    {
        com.lxq.cloud.module.game.dto.WsMahjongActionRequest request =
                objectMapper.treeToValue(data, com.lxq.cloud.module.game.dto.WsMahjongActionRequest.class);
        if (request.getRoomId() == null || request.getRoomId() <= 0)
        {
            throw new ServiceException("房间ID不合法");
        }
        com.lxq.cloud.module.game.dto.MahjongActionRequest action = new com.lxq.cloud.module.game.dto.MahjongActionRequest();
        action.setAction(request.getAction());
        action.setTile(request.getTile());
        action.setGangKind(request.getGangKind());
        mahjongRealtimeService.act(userId, request.getRoomId(), action);
    }

    /** 狼人杀动作（werewolf_action 帧；REST /api/game/werewolf/rooms/{id}/action 备用；WerewolfRealtimeService 编排推送） */
    private void handleWerewolfAction(Long userId, JsonNode data)
            throws com.fasterxml.jackson.core.JsonProcessingException
    {
        com.lxq.cloud.module.game.dto.WsWerewolfActionRequest request =
                objectMapper.treeToValue(data, com.lxq.cloud.module.game.dto.WsWerewolfActionRequest.class);
        if (request.getRoomId() == null || request.getRoomId() <= 0)
        {
            throw new ServiceException("房间ID不合法");
        }
        com.lxq.cloud.module.game.dto.WerewolfActionRequest action = new com.lxq.cloud.module.game.dto.WerewolfActionRequest();
        action.setAction(request.getAction());
        action.setTarget(request.getTarget());
        action.setText(request.getText());
        werewolfRealtimeService.act(userId, request.getRoomId(), action);
    }

    /** 向我全部进行中对局的对手推在线状态变化 */
    private void broadcastPresenceToOpponents(Long userId, boolean online, LocalDateTime since)
    {
        List<GameRoom> playing = roomMapper.selectPlayingByUser(userId);
        for (GameRoom room : playing)
        {
            Long opponentId = Objects.equals(room.getBlackPlayerId(), userId)
                    ? room.getWhitePlayerId() : room.getBlackPlayerId();
            if (opponentId == null)
            {
                continue;
            }
            GamePresenceVO presence = new GamePresenceVO();
            presence.setRoomId(room.getId());
            presence.setUserId(userId);
            presence.setOnline(online);
            presence.setSince(since);
            pushService.pushPresence(opponentId, presence);
        }
    }

    /**
     * 服务端空闲回收：90 秒无入站帧即关闭连接，走标准 afterConnectionClosed
     * 清理注册表与离线时间戳（与 im 同款，容器 maxIdleTimeout 在嵌入式 Tomcat 下不生效）。
     */
    private void applyIdleTimeout(WebSocketSession session)
    {
        try
        {
            if (session instanceof org.springframework.web.socket.adapter.standard.StandardWebSocketSession standard)
            {
                standard.getNativeSession().setMaxIdleTimeout(IDLE_TIMEOUT_MS);
            }
        }
        catch (RuntimeException exception)
        {
            log.warn("游戏 WS 空闲回收设置失败，sessionId={}，reason={}",
                    session.getId(), String.valueOf(exception));
        }
    }

    private String safeType(String payload)
    {
        try
        {
            return objectMapper.readTree(payload).path("type").asText("unknown");
        }
        catch (com.fasterxml.jackson.core.JsonProcessingException ignored)
        {
            return "unknown";
        }
    }

    private Long extractRoomId(String payload)
    {
        try
        {
            JsonNode node = objectMapper.readTree(payload).path("data").path("roomId");
            return node.isNumber() ? node.asLong() : null;
        }
        catch (com.fasterxml.jackson.core.JsonProcessingException ignored)
        {
            return null;
        }
    }

    private Long userId(WebSocketSession session)
    {
        Object value = session.getAttributes().get(GameWebSocketAttributes.USER_ID);
        if (value instanceof Long userId)
        {
            return userId;
        }
        if (value != null)
        {
            return Long.valueOf(value.toString());
        }
        throw new IllegalStateException("游戏 WebSocket 会话缺少认证用户");
    }
}
