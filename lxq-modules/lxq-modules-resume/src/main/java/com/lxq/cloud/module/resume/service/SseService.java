package com.lxq.cloud.module.resume.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * SSE 推送服务：前端订阅 /api/flow/{flowId}/events 后，节点状态变更实时推送
 */
@Slf4j
@Service
public class SseService {

    private static final long TIMEOUT = 30 * 60 * 1000L;

    /** flowId -> 订阅该流程的 emitter 列表 */
    private final Map<String, List<SseEmitter>> emitters = new ConcurrentHashMap<>();

    public SseEmitter subscribe(String flowId) {
        SseEmitter emitter = new SseEmitter(TIMEOUT);
        emitters.computeIfAbsent(flowId, k -> new CopyOnWriteArrayList<>()).add(emitter);
        emitter.onCompletion(() -> remove(flowId, emitter));
        emitter.onTimeout(() -> remove(flowId, emitter));
        emitter.onError(e -> remove(flowId, emitter));
        return emitter;
    }

    /**
     * 广播事件（事件体为可 JSON 序列化的 Map）
     */
    public void broadcast(String flowId, String eventName, Object data) {
        List<SseEmitter> list = emitters.get(flowId);
        if (list == null) {
            return;
        }
        for (SseEmitter emitter : list) {
            try {
                emitter.send(SseEmitter.event().name(eventName).data(data));
            } catch (IOException e) {
                log.debug("SSE 推送失败，移除 emitter: {}", e.getMessage());
                remove(flowId, emitter);
            }
        }
    }

    private void remove(String flowId, SseEmitter emitter) {
        List<SseEmitter> list = emitters.get(flowId);
        if (list != null) {
            list.remove(emitter);
            if (list.isEmpty()) {
                emitters.remove(flowId);
            }
        }
    }
}
