package com.lxq.cloud.module.im.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.im.entity.ImMessage;
import com.lxq.cloud.module.im.mapper.ImMessageMapper;
import com.lxq.common.core.event.GameInviteEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 游戏邀请事件的 IM 侧消费（跨模块事件，game 模块发布）：在邀请双方单聊会话维护一条
 * msgType=7 的对局邀请卡片消息——发出邀请即落库持久化（点击卡片进入对局），
 * 接受/拒绝/取消后同步改写卡片 status（历史可追溯，在线双方由房间页实时状态兜底展示）。
 *
 * <p>AFTER_COMMIT + fallbackExecution=true（game 侧发布点可能无事务上下文）；
 * 落库走 sendSystemMessage 的 REQUIRES_NEW 独立事务。
 *
 * @author lxq
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class GameInviteEventListener
{
    private static final String CARD_ID_PREFIX = "sys-game-invite-";

    private final ImMessageService messageService;

    private final ImMessageMapper messageMapper;

    private final ObjectMapper objectMapper;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onGameInvite(GameInviteEvent event)
    {
        try
        {
            if (GameInviteEvent.STATUS_PENDING.equals(event.status()))
            {
                String content = writeCardContent(event, GameInviteEvent.STATUS_PENDING);
                messageService.sendSystemMessage(event.inviterId(), event.inviteeId(),
                        ImMessageContentValidator.GAME_INVITE_MESSAGE_TYPE, content,
                        CARD_ID_PREFIX + event.inviteId());
                return;
            }
            updateCardStatus(event);
        }
        catch (Exception exception)
        {
            // 卡片是增强体验，失败不影响邀请主流程（铃铛通知与大厅列表仍在）
            log.warn("对局邀请卡片处理失败，inviteId={}，status={}，reason={}",
                    event.inviteId(), event.status(), String.valueOf(exception));
        }
    }

    /** 接受/拒绝/取消：改写已落库卡片的 status 字段（不动消息其余内容） */
    private void updateCardStatus(GameInviteEvent event)
    {
        String clientMsgId = CARD_ID_PREFIX + event.inviteId();
        ImMessage card = messageMapper.selectByClientMessage(event.inviterId(), clientMsgId);
        if (card == null)
        {
            return;
        }
        try
        {
            var node = objectMapper.readTree(card.getContent());
            if (node instanceof com.fasterxml.jackson.databind.node.ObjectNode objectNode)
            {
                objectNode.put("status", event.status());
                card.setContent(objectMapper.writeValueAsString(objectNode));
                messageMapper.updateById(card);
            }
        }
        catch (Exception exception)
        {
            log.warn("对局邀请卡片状态更新失败，inviteId={}，reason={}",
                    event.inviteId(), String.valueOf(exception));
        }
    }

    private String writeCardContent(GameInviteEvent event, String status)
    {
        try
        {
            var node = objectMapper.createObjectNode();
            node.put("inviteId", event.inviteId());
            node.put("roomId", event.roomId());
            node.put("roomNo", event.roomNo());
            node.put("gameType", event.gameType());
            node.put("gameName", event.gameName());
            node.put("status", status);
            return objectMapper.writeValueAsString(node);
        }
        catch (Exception exception)
        {
            throw new IllegalStateException("邀请卡片序列化失败", exception);
        }
    }
}
