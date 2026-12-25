package com.lxq.cloud.module.im.federation;

import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** 启动后补取之前没能导入、只显示成文字的跨站媒体。逐条下载较慢，不占用启动过程。 */
@Component
@RequiredArgsConstructor
class ImFederationMediaRepair
{
    private static final Logger log = LoggerFactory.getLogger(ImFederationMediaRepair.class);

    private final ImFederationStore store;

    @EventListener(ApplicationReadyEvent.class)
    public void start()
    {
        if (!store.isEnabled()) return;
        Thread worker = new Thread(() -> {
            try
            {
                int restored = store.restoreFallbackMedia();
                if (restored > 0) log.info("已恢复 {} 条跨站媒体消息", restored);
            }
            catch (RuntimeException exception)
            {
                log.warn("恢复跨站媒体消息失败", exception);
            }
        }, "im-federation-media-repair");
        worker.setDaemon(true);
        worker.start();
    }
}
