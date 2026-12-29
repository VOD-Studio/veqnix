package com.lxq.cloud.module.resume.graph;

import com.lxq.cloud.module.resume.entity.FlowInstance;
import com.lxq.cloud.module.resume.entity.FlowNodeRecord;
import com.lxq.cloud.module.resume.repository.FlowInstanceRepository;
import com.lxq.cloud.module.resume.repository.FlowNodeRecordRepository;
import com.lxq.cloud.module.resume.repository.RuleConfigRepository;
import com.lxq.cloud.module.resume.service.SseService;
import com.alibaba.cloud.ai.graph.OverAllState;
import com.alibaba.cloud.ai.graph.action.NodeAction;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * 节点状态装饰器：包装所有 NodeAction，
 * 负责 ①写节点执行记录（状态/耗时/详细输出）②更新流程当前节点 ③SSE 广播 ④最小停留时长（看板节奏）。
 * 节点约定：返回 Map 中 {@link FlowKeys#NODE_PASSED}=false 表示“已完成但不通过”（看板红色），
 * {@link FlowKeys#NODE_DETAIL} 为节点详细输出（写入 detail 并从状态中剔除）。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class NodeStatusDecorator {

    private final FlowNodeRecordRepository recordRepository;
    private final FlowInstanceRepository flowInstanceRepository;
    private final SseService sseService;
    private final RuleConfigRepository ruleConfigRepository;

    /** 配置文件兜底值（规则表无配置时使用） */
    @org.springframework.beans.factory.annotation.Value("${hr.flow.min-node-ms:3000}")
    private long defaultMinNodeMs;

    /**
     * 节点最小停留毫秒数：优先取规则表 flow.node.min.ms（后台「规则配置」可动态修改），
     * 未配置/非法值回落到 application.yml 的 hr.flow.min-node-ms
     */
    private long minNodeMs() {
        return ruleConfigRepository.findByRuleKey("flow.node.min.ms")
                .filter(r -> Boolean.TRUE.equals(r.getEnabled()))
                .map(r -> {
                    try {
                        return Long.parseLong(r.getRuleValue().trim());
                    } catch (NumberFormatException e) {
                        return defaultMinNodeMs;
                    }
                })
                .orElse(defaultMinNodeMs);
    }

    public NodeAction wrap(String nodeKey, NodeAction delegate) {
        return state -> {
            String flowId = state.value(FlowKeys.FLOW_ID, "");
            markRunning(flowId, nodeKey);
            long start = System.currentTimeMillis();
            try {
                Map<String, Object> result = new HashMap<>(delegate.apply(state));
                dwell(start);
                boolean passed = !Boolean.FALSE.equals(result.remove(FlowKeys.NODE_PASSED));
                String detail = Objects.toString(result.remove(FlowKeys.NODE_DETAIL), "");
                markFinished(flowId, nodeKey, passed ? FlowNodeRecord.PASSED : FlowNodeRecord.FAILED,
                        detail, start);
                return result;
            } catch (Exception e) {
                dwell(start);
                log.error("节点执行异常: flowId={}, node={}", flowId, nodeKey, e);
                markFinished(flowId, nodeKey, FlowNodeRecord.FAILED, "节点异常: " + e.getMessage(), start);
                flowInstanceRepository.findByFlowId(flowId).ifPresent(f -> {
                    f.setStatus(FlowInstance.STATUS_FAILED);
                    flowInstanceRepository.save(f);
                    broadcastFlow(f);
                });
                throw e;
            }
        };
    }

    /** 补足最小停留时长，让看板状态切换可感知 */
    private void dwell(long start) {
        long remaining = minNodeMs() - (System.currentTimeMillis() - start);
        if (remaining > 0) {
            try {
                Thread.sleep(remaining);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /** HITL 等待标记（流程挂起在 writtenExam 前时调用） */
    public void markWaitingHuman(String flowId, String nodeKey) {
        recordRepository.findByFlowIdAndNodeKey(flowId, nodeKey).ifPresent(record -> {
            record.setStatus(FlowNodeRecord.WAITING_HUMAN);
            recordRepository.save(record);
            sseService.broadcast(flowId, "node", toEvent(record));
        });
    }

    /** 公开：流程启动后立即把首个节点标记为进行中，前端即时反馈 */
    public void markRunning(String flowId, String nodeKey) {
        FlowNodeRecord record = recordRepository.findByFlowIdAndNodeKey(flowId, nodeKey)
                .orElseGet(() -> new FlowNodeRecord(flowId, nodeKey, FlowNodes.nameOf(nodeKey)));
        record.setStatus(FlowNodeRecord.RUNNING);
        record.setStartedAt(LocalDateTime.now());
        recordRepository.save(record);
        flowInstanceRepository.findByFlowId(flowId).ifPresent(f -> {
            f.setCurrentNode(nodeKey);
            flowInstanceRepository.save(f);
        });
        sseService.broadcast(flowId, "node", toEvent(record));
    }

    public void recordBackgroundReview(String flowId, boolean passed, String result) {
        markFinished(flowId, "backgroundCheck", passed ? FlowNodeRecord.PASSED : FlowNodeRecord.FAILED,
                result, System.currentTimeMillis());
    }

    private void markFinished(String flowId, String nodeKey, String status, String detail, long start) {
        FlowNodeRecord record = recordRepository.findByFlowIdAndNodeKey(flowId, nodeKey)
                .orElseGet(() -> new FlowNodeRecord(flowId, nodeKey, FlowNodes.nameOf(nodeKey)));
        record.setStatus(status);
        record.setDetail(detail);
        record.setEndedAt(LocalDateTime.now());
        record.setDurationMs(System.currentTimeMillis() - start);
        recordRepository.save(record);
        sseService.broadcast(flowId, "node", toEvent(record));
    }

    private Map<String, Object> toEvent(FlowNodeRecord record) {
        Map<String, Object> event = new HashMap<>();
        event.put("flowId", record.getFlowId());
        event.put("nodeKey", record.getNodeKey());
        event.put("nodeName", record.getNodeName());
        event.put("status", record.getStatus());
        event.put("detail", record.getDetail());
        event.put("durationMs", record.getDurationMs());
        return event;
    }

    private void broadcastFlow(FlowInstance flow) {
        Map<String, Object> event = new HashMap<>();
        event.put("flowId", flow.getFlowId());
        event.put("flowStatus", flow.getStatus());
        sseService.broadcast(flow.getFlowId(), "flow", event);
    }
}
