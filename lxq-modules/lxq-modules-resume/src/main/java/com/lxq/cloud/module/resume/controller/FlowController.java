package com.lxq.cloud.module.resume.controller;

import com.lxq.cloud.module.resume.service.ExamAnswerService;
import com.lxq.cloud.module.resume.service.FlowEngineService;
import com.lxq.cloud.module.resume.service.SseService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;
import java.util.Map;

/**
 * 流程状态与 HITL 交互接口
 */
@RestController
@RequestMapping("/api/flow")
@RequiredArgsConstructor
public class FlowController {

    private final FlowEngineService flowEngineService;
    private final ExamAnswerService examAnswerService;
    private final SseService sseService;

    /** 流程完整快照（节点状态/评分/题目/Offer） */
    @GetMapping("/{flowId}")
    public Map<String, Object> snapshot(@PathVariable("flowId") String flowId) {
        return flowEngineService.snapshot(flowId);
    }

    /** SSE 订阅：节点状态变更实时推送 */
    @GetMapping("/{flowId}/events")
    public SseEmitter events(@PathVariable("flowId") String flowId) {
        return sseService.subscribe(flowId);
    }

    /**
     * 候选人提交笔试作答（全部答完自动恢复流程，无需人工确认）
     * body: {"answers": [{"questionId": 1, "answer": "..."}]}
     */
    @PostMapping("/{flowId}/exam/answers")
    public Map<String, Object> submitAnswers(@PathVariable("flowId") String flowId,
                                             @RequestBody Map<String, List<Map<String, Object>>> body) {
        List<Map<String, Object>> answers = requireAnswers(body);
        boolean resumed = flowEngineService.submitAnswers(flowId, answers);
        return Map.of("saved", answers.size(), "resumed", resumed);
    }

    /**
     * 保存未交卷的作答，可只传改动过的题；下次打开从流程快照的 questions[].answer 取回
     * body: {"answers": [{"questionId": 1, "answer": "..."}]}
     */
    @PutMapping("/{flowId}/exam/draft")
    public Map<String, Object> saveDraft(@PathVariable("flowId") String flowId,
                                         @RequestBody Map<String, List<Map<String, Object>>> body) {
        List<Map<String, Object>> answers = requireAnswers(body);
        examAnswerService.saveDraft(flowId, answers);
        return Map.of("saved", answers.size());
    }

    private static List<Map<String, Object>> requireAnswers(Map<String, List<Map<String, Object>>> body) {
        List<Map<String, Object>> answers = body.get("answers");
        if (answers == null) {
            throw new IllegalArgumentException("answers 不能为空");
        }
        return answers;
    }

    /**
     * 【HITL 回调】提取信息与表单不一致时，用户逐项确认最终值 → 恢复流程
     * body: {"name": "...", "phone": "...", "email": "..."}
     */
    @PostMapping("/{flowId}/extract/confirm")
    public Map<String, Object> confirmExtract(@PathVariable("flowId") String flowId,
                                              @RequestBody Map<String, String> fields) {
        flowEngineService.confirmExtract(flowId, fields);
        return Map.of("flowId", flowId, "status", "RESUMED");
    }
}
