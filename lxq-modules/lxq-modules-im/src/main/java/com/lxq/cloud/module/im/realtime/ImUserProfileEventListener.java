package com.lxq.cloud.module.im.realtime;

import com.lxq.common.core.event.UserProfileChangedEvent;
import com.lxq.cloud.module.im.federation.ImFederationStore;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
@RequiredArgsConstructor
@Slf4j
public class ImUserProfileEventListener
{
    private final ImRealtimePublisher realtimePublisher;
    private final ImFederationStore federation;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onProfileChanged(UserProfileChangedEvent event)
    {
        realtimePublisher.publishProfileChanged(event.userId());
        try { federation.appendProfileChange(event.userId()); }
        catch (RuntimeException exception) { log.warn("用户资料联邦同步入队失败 userId={}", event.userId(), exception); }
    }
}
