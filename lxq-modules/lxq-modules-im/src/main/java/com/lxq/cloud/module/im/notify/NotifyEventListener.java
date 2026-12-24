package com.lxq.cloud.module.im.notify;

import com.lxq.cloud.module.im.notify.service.ImNotifyService;
import com.lxq.cloud.module.im.notify.vo.ImNotifyVO;
import com.lxq.cloud.module.im.realtime.ImRealtimePublisher;
import com.lxq.common.core.event.UserModifiedEvent;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.Objects;

/**
 * 用户数据被他人修改事件的消费入口：事务提交后落 im_notify 并经 WS 实时推送。
 *
 * <p>fallbackExecution = true：部分埋点方法无事务（单语句 autocommit / 控制器层发布），
 * 默认 AFTER_COMMIT 监听会直接不触发，需兜底为立即执行。</p>
 *
 * <p>注意：本监听器在 im 模块内，仅单体分支生效（微服务分支无消费者，功能静默降级）。</p>
 *
 * @author lxq
 */
@Component
@RequiredArgsConstructor
public class NotifyEventListener
{
    private static final Logger log = LoggerFactory.getLogger(NotifyEventListener.class);

    private final ImNotifyService notifyService;
    private final ImRealtimePublisher realtimePublisher;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onUserModified(UserModifiedEvent event)
    {
        // 集中防线：内部/定时/自助调用无登录上下文（actor 为空）与本人操作一律不提醒，
        // 业务埋点侧无需重复判断。
        if (event.actorUserId() == null || event.targetUserId() == null
                || Objects.equals(event.actorUserId(), event.targetUserId()))
        {
            return;
        }
        try
        {
            ImNotifyVO view = notifyService.create(event);
            realtimePublisher.publishNotify(event.targetUserId(), view);
        }
        catch (Exception exception)
        {
            // AFTER_COMMIT 阶段的异常会抛回已提交的业务调用方污染原响应，通知失败只记日志。
            log.error("站内通知写入/推送失败，targetUserId={}，domain={}",
                    event.targetUserId(), event.domain(), exception);
        }
    }
}
