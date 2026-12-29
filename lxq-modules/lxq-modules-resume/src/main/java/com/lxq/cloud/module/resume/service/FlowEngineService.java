package com.lxq.cloud.module.resume.service;

import com.alibaba.cloud.ai.graph.CompiledGraph;
import com.alibaba.cloud.ai.graph.RunnableConfig;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.resume.entity.Candidate;
import com.lxq.cloud.module.resume.entity.FlowInstance;
import com.lxq.cloud.module.resume.entity.FlowNodeRecord;
import com.lxq.cloud.module.resume.graph.FlowKeys;
import com.lxq.cloud.module.resume.graph.FlowNodes;
import com.lxq.cloud.module.resume.graph.NodeStatusDecorator;
import com.lxq.cloud.module.resume.repository.CandidateRepository;
import com.lxq.cloud.module.resume.repository.FlowInstanceRepository;
import com.lxq.cloud.module.resume.repository.FlowNodeRecordRepository;
import com.lxq.cloud.module.resume.repository.OfferInfoRepository;
import com.lxq.cloud.module.resume.repository.QuestionRepository;
import com.lxq.cloud.module.resume.repository.ResumeFileRepository;
import com.lxq.cloud.module.resume.repository.ScoreRecordRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * 流程引擎：启动流程、HITL 恢复、状态快照查询、SSE 广播。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FlowEngineService {

    private final CompiledGraph hrScreeningGraph;
    private final FlowInstanceRepository flowInstanceRepository;
    private final FlowNodeRecordRepository recordRepository;
    private final CandidateRepository candidateRepository;
    private final ScoreRecordRepository scoreRecordRepository;
    private final QuestionRepository questionRepository;
    private final OfferInfoRepository offerInfoRepository;
    private final ResumeFileRepository resumeFileRepository;
    private final ExamAnswerService examAnswerService;
    private final NodeStatusDecorator nodeStatusDecorator;
    private final SseService sseService;
    private final ObjectMapper objectMapper;

    /**
     * 启动筛选流程（异步执行，立即返回 flowId）
     */
    public FlowInstance start(Long candidateId) {
        Candidate candidate = candidateRepository.findById(candidateId)
                .orElseThrow(() -> new IllegalArgumentException("候选人不存在: " + candidateId));
        String flowId = UUID.randomUUID().toString().replace("-", "");

        FlowInstance instance = new FlowInstance();
        instance.setFlowId(flowId);
        instance.setCandidateId(candidateId);
        instance.setStatus(FlowInstance.STATUS_RUNNING);
        flowInstanceRepository.save(instance);

        // 预创建全部节点记录（PENDING，前端看板灰色）
        recordRepository.saveAll(FlowNodes.ALL.stream()
                .map(n -> new FlowNodeRecord(flowId, n.key(), n.name()))
                .toList());

        Map<String, Object> initialState = new HashMap<>();
        initialState.put(FlowKeys.FLOW_ID, flowId);
        initialState.put(FlowKeys.CANDIDATE_ID, candidateId);
        // 启动即把首个节点标记为进行中并广播，前端立即看到反馈
        nodeStatusDecorator.markRunning(flowId, "extract");
        runAsync(flowId, initialState);
        log.info("流程已启动: flowId={}, candidate={}", flowId, candidate.getName());
        return instance;
    }

    /**
     * 候选人提交笔试作答；全部题目作答完成后自动恢复流程（无需 HR 确认）
     *
     * @return 是否已自动恢复流程
     */
    public boolean submitAnswers(String flowId, List<Map<String, Object>> answers) {
        if (!examAnswerService.submit(flowId, answers)) {
            return false;
        }
        resumeAt(flowId, FlowNodes.HITL_NODE, Map.of(FlowKeys.HUMAN_CONFIRMED, true));
        log.info("全部题目作答完成，自动恢复流程: flowId={}", flowId);
        return true;
    }

    /**
     * 【HITL 回调】用户确认简历提取信息与表单填写不一致的字段 → 应用最终值并恢复流程
     *
     * @param fields 最终采用的值（name/phone/email）
     */
    public void confirmExtract(String flowId, Map<String, String> fields) {
        FlowInstance instance = getFlow(flowId);
        if (!FlowInstance.STATUS_WAITING_HUMAN.equals(instance.getStatus()) || !FlowNodes.HITL_EXTRACT_NODE.equals(instance.getCurrentNode())) {
            throw new IllegalStateException("当前流程不在人工介入等待状态: " + instance.getStatus());
        }
        Candidate candidate = candidateRepository.findById(instance.getCandidateId())
                .orElseThrow(() -> new IllegalStateException("候选人不存在"));
        if ("FAILED".equals(candidate.getExtractStatus()) ||
                com.lxq.cloud.module.resume.graph.node.ExtractNode.incomplete(candidate)) {
            throw new IllegalStateException("简历识别不完整，请补录资料后再确认");
        }
        if (fields.get("name") != null && !fields.get("name").isBlank()) {
            candidate.setName(fields.get("name").trim());
        }
        if (fields.get("phone") != null && !fields.get("phone").isBlank()) {
            candidate.setPhone(fields.get("phone").trim());
        }
        if (fields.get("email") != null && !fields.get("email").isBlank()) {
            candidate.setEmail(fields.get("email").trim());
        }
        candidateRepository.save(candidate);
        instance.setStatus(FlowInstance.STATUS_RUNNING);
        flowInstanceRepository.save(instance);
        resumeAt(flowId, FlowNodes.HITL_EXTRACT_NODE, Map.of(FlowKeys.EXTRACT_CONFIRMED, true));
        log.info("信息确认完成，流程恢复: flowId={}", flowId);
    }

    public void reviewBackground(String flowId, boolean passed, Long reviewer) {
        if (flowInstanceRepository.claimReview(flowId) != 1) {
            throw new IllegalStateException("该流程不在待复核状态，请刷新后重试");
        }
        String result = (passed ? "PASS" : "FAIL") + " 人工核验，操作人 " + reviewer;
        try {
            nodeStatusDecorator.recordBackgroundReview(flowId, passed, result);
            resumeAt(flowId, "backgroundCheck", Map.of(FlowKeys.BG_RESULT, result, FlowKeys.LOGS, List.of(result)));
        } catch (RuntimeException e) {
            markFlowFailed(flowId);
            throw e;
        }
    }

    /** 通用断点恢复：写入人工反馈 → 从挂起节点继续 */
    private void resumeAt(String flowId, String nodeKey, Map<String, Object> feedback) {
        CompletableFuture.runAsync(() -> {
            try {
                RunnableConfig config = RunnableConfig.builder().threadId(flowId).build();
                RunnableConfig updated = hrScreeningGraph.updateState(config, feedback, nodeKey);
                hrScreeningGraph.invoke(Map.of(), updated);
                afterRun(flowId);
            } catch (Exception e) {
                log.error("流程恢复执行异常: flowId={}, node={}", flowId, nodeKey, e);
                markFlowFailed(flowId);
            }
        });
    }

    private void runAsync(String flowId, Map<String, Object> initialState) {
        CompletableFuture.runAsync(() -> {
            try {
                RunnableConfig config = RunnableConfig.builder().threadId(flowId).build();
                hrScreeningGraph.invoke(initialState, config);
                afterRun(flowId);
            } catch (Exception e) {
                log.error("流程执行异常: flowId={}", flowId, e);
                markFlowFailed(flowId);
            }
        });
    }

    private void markFlowFailed(String flowId) {
        flowInstanceRepository.findByFlowId(flowId).ifPresent(f -> {
            f.setStatus(FlowInstance.STATUS_FAILED);
            flowInstanceRepository.save(f);
            broadcastFlow(f);
        });
    }

    /**
     * 一次 invoke 返回后的状态收尾：终态（通过/淘汰）或挂起在某个 HITL 节点
     */
    private void afterRun(String flowId) {
        List<FlowNodeRecord> records = recordRepository.findByFlowIdOrderByIdAsc(flowId);
        boolean offerDone = records.stream()
                .anyMatch(r -> "offer".equals(r.getNodeKey()) && FlowNodeRecord.PASSED.equals(r.getStatus()));
        boolean rejected = records.stream()
                .anyMatch(r -> "reject".equals(r.getNodeKey()) && FlowNodeRecord.PASSED.equals(r.getStatus()));

        FlowInstance instance = getFlow(flowId);
        if (offerDone) {
            instance.setStatus(FlowInstance.STATUS_FINISHED_PASSED);
            instance.setCurrentNode(null);
        } else if (rejected) {
            instance.setStatus(FlowInstance.STATUS_FINISHED_REJECTED);
            instance.setCurrentNode(null);
        } else {
            // 挂起点：初筛未开始说明停在「信息确认」，否则停在「笔试作答」
            boolean filterStarted = records.stream()
                    .anyMatch(r -> "filter".equals(r.getNodeKey()) && !FlowNodeRecord.PENDING.equals(r.getStatus()));
            boolean decisionDone = records.stream().anyMatch(r -> "decision".equals(r.getNodeKey())
                    && FlowNodeRecord.PASSED.equals(r.getStatus()));
            String waitingNode = decisionDone ? "backgroundCheck"
                    : filterStarted ? FlowNodes.HITL_NODE : FlowNodes.HITL_EXTRACT_NODE;
            instance.setStatus(FlowInstance.STATUS_WAITING_HUMAN);
            // 挂起期间保留 currentNode=等待的 HITL 节点：前端快照凭它渲染信息确认/笔试作答组件
            instance.setCurrentNode(waitingNode);
            nodeStatusDecorator.markWaitingHuman(flowId, waitingNode);
        }
        flowInstanceRepository.save(instance);
        broadcastFlow(instance);
    }

    /**
     * 流程完整快照：流程 + 节点记录 + 候选人 + 评分 + 题目 + Offer + 提取冲突项
     */
    public Map<String, Object> snapshot(String flowId) {
        FlowInstance instance = getFlow(flowId);
        List<FlowNodeRecord> records = recordRepository.findByFlowIdOrderByIdAsc(flowId);
        Map<String, Object> snapshot = new HashMap<>();
        snapshot.put("flow", instance);
        snapshot.put("nodes", records);
        snapshot.put("candidate", candidateRepository.findById(instance.getCandidateId()).orElse(null));
        snapshot.put("scores", scoreRecordRepository.findByFlowId(flowId));
        snapshot.put("questions", questionRepository.findByFlowIdOrderByIdAsc(flowId));
        snapshot.put("offer", offerInfoRepository.findByFlowId(flowId).orElse(null));
        snapshot.put("hasResume", resumeFileRepository.existsByCandidateId(instance.getCandidateId()));
        // 信息确认弹框的逐项选择数据：姓名/手机/邮箱的「表单填写值 vs 简历识别值」
        snapshot.put("extractConflicts", parseExtractConflicts(records));
        return snapshot;
    }

    /**
     * 从 extract 节点 detail 末尾的 CONFLICTS:JSON 解析冲突项（ExtractNode 在不一致时写入）。
     * 挂在信息确认节点的流程必有冲突项；解析失败返回空表，前端退化为纯确认。
     */
    private List<Map<String, String>> parseExtractConflicts(List<FlowNodeRecord> records) {
        String marker = "\nCONFLICTS:";
        for (FlowNodeRecord r : records) {
            if (!"extract".equals(r.getNodeKey()) || r.getDetail() == null) {
                continue;
            }
            int idx = r.getDetail().indexOf(marker);
            if (idx < 0) {
                return List.of();
            }
            try {
                return objectMapper.readValue(r.getDetail().substring(idx + marker.length()),
                        new TypeReference<List<Map<String, String>>>() {
                        });
            } catch (Exception e) {
                log.warn("解析提取冲突项失败: flowId={}, {}", r.getFlowId(), e.getMessage());
                return List.of();
            }
        }
        return List.of();
    }

    public FlowInstance getFlow(String flowId) {
        return flowInstanceRepository.findByFlowId(flowId)
                .orElseThrow(() -> new IllegalArgumentException("流程不存在: " + flowId));
    }

    private void broadcastFlow(FlowInstance flow) {
        Map<String, Object> event = new HashMap<>();
        event.put("flowId", flow.getFlowId());
        event.put("flowStatus", flow.getStatus());
        event.put("finalGrade", flow.getFinalGrade());
        event.put("finalScore", flow.getFinalScore());
        sseService.broadcast(flow.getFlowId(), "flow", event);
    }
}
