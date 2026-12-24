package com.lxq.cloud.module.im.service;

import com.lxq.cloud.module.im.entity.ImMessage;
import com.lxq.cloud.module.im.mapper.ImMessageMapper;
import com.lxq.cloud.module.im.realtime.ImRealtimePublisher;
import com.lxq.cloud.module.im.vo.ImMessageVO;
import com.lxq.cloud.module.im.vo.ImReceiptVO;
import com.lxq.cloud.module.im.websocket.ImSessionRegistry;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 用户上线后的离线消息自动补发服务。
 *
 * @author lxq
 */
@Service
@RequiredArgsConstructor
public class ImOfflineMessageService
{
    private static final int BATCH_SIZE = 200;
    private static final int MAX_BATCHES = 20;

    private final ImMessageMapper messageMapper;
    private final ImSessionRegistry sessionRegistry;
    private final ImRealtimePublisher realtimePublisher;

    @Async
    public void sync(Long userId)
    {
        int delivered = 0;
        boolean truncated = false;
        for (int batch = 0; batch < MAX_BATCHES; batch++)
        {
            List<ImMessage> messages = messageMapper.selectPendingDelivery(userId, BATCH_SIZE);
            if (messages.isEmpty())
            {
                break;
            }
            for (ImMessage message : messages)
            {
                ImMessageVO view = ImMessageVO.from(message);
                if (sessionRegistry.sendToUser(userId, "message", view) == 0)
                {
                    // 补发中途已全部断线：剩余消息保持未投递，下次上线再补；否则同一批会被反复查 20 轮
                    return;
                }
                if (messageMapper.markDelivered(message.getId(), userId) > 0)
                {
                    delivered++;
                    realtimePublisher.publishReceipt(message.getSenderId(),
                            new ImReceiptVO(message.getConversationId(), message.getId(),
                                    ImMessageService.STATUS_DELIVERED, LocalDateTime.now()));
                }
            }
            if (messages.size() < BATCH_SIZE)
            {
                break;
            }
            if (batch == MAX_BATCHES - 1)
            {
                truncated = true;
            }
        }
        sessionRegistry.sendToUser(userId, "offline_sync_complete",
                Map.of("delivered", delivered, "hasMore", truncated));
    }
}
