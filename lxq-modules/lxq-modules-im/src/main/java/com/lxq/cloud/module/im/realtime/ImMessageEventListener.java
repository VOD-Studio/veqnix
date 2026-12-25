package com.lxq.cloud.module.im.realtime;

import com.lxq.cloud.module.im.collab.event.ImCollabEvent;
import com.lxq.cloud.module.im.event.ImAppearanceChangedEvent;
import com.lxq.cloud.module.im.event.ImConversationNotifyChangedEvent;
import com.lxq.cloud.module.im.event.ImConversationPinChangedEvent;
import com.lxq.cloud.module.im.event.ImMessageCreatedEvent;
import com.lxq.cloud.module.im.event.ImMessageUpdatedEvent;
import com.lxq.cloud.module.im.event.ImReceiptCreatedEvent;
import com.lxq.cloud.module.im.event.ImVisibilityChangedEvent;
import com.lxq.cloud.module.im.group.event.ImGroupActionEvent;
import com.lxq.cloud.module.im.group.event.ImGroupMessageCreatedEvent;
import com.lxq.cloud.module.im.group.service.ImGroupPinService;
import com.lxq.cloud.module.im.group.vo.ImGroupEventVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 数据库事务提交后的实时推送入口。
 *
 * @author lxq
 */
@Component
@RequiredArgsConstructor
public class ImMessageEventListener
{
    private final ImRealtimePublisher realtimePublisher;
    private final ImGroupPinService groupPinService;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onMessageCreated(ImMessageCreatedEvent event)
    {
        // 同步发送者的其他设备，并向接收者所有在线设备投递。
        realtimePublisher.publishMessage(event.message().getSenderId(), event.message());
        if (event.notifyReceiver())
        {
            realtimePublisher.publishMessage(event.message().getReceiverId(), event.message());
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onMessageUpdated(ImMessageUpdatedEvent event)
    {
        event.targetUserIds().forEach(userId ->
                realtimePublisher.publishMessageUpdated(userId, event.message()));
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onReceiptCreated(ImReceiptCreatedEvent event)
    {
        realtimePublisher.publishReceipt(event.targetUserId(), event.receipt());
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onVisibilityChanged(ImVisibilityChangedEvent event)
    {
        realtimePublisher.publishVisibility(event.userId(), event.visibility());
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onAppearanceChanged(ImAppearanceChangedEvent event)
    {
        realtimePublisher.publishAppearanceChanged(event);
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onConversationPinChanged(ImConversationPinChangedEvent event)
    {
        realtimePublisher.publishConversationPin(event.userId(), event.pin());
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onConversationNotifyChanged(ImConversationNotifyChangedEvent event)
    {
        realtimePublisher.publishConversationNotify(event.userId(), event.state());
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onGroupMessageCreated(ImGroupMessageCreatedEvent event)
    {
        // 逐成员投递（含发送者本人：多端同步与 message_ack 之外的设备）。推送目标
        // 用事件携带的事务内快照，不现查成员表（撤回/解散等场景下现查会失真）。
        event.memberIds().forEach(userId ->
                realtimePublisher.publishGroupMessage(userId, event.message()));
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onGroupAction(ImGroupActionEvent event)
    {
        ImGroupActionEvent delivery = ImGroupEventVO.ACTION_PIN_ADDED.equals(event.payload().getAction())
                ? groupPinService.snapshotPinAddedDelivery(event) : event;
        if (delivery != null)
        {
            delivery.targetUserIds().forEach(userId ->
                    realtimePublisher.publishGroupEvent(userId, delivery.payload()));
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onCollabEvent(ImCollabEvent event)
    {
        event.targetUserIds().forEach(userId ->
                realtimePublisher.publishCollab(userId, event.payload()));
    }
}
