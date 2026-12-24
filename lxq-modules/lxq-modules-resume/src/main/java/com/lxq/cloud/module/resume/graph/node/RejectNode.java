package com.lxq.cloud.module.resume.graph.node;

import com.alibaba.cloud.ai.graph.OverAllState;
import com.alibaba.cloud.ai.graph.action.NodeAction;
import com.lxq.cloud.module.resume.entity.Candidate;
import com.lxq.cloud.module.resume.graph.FlowKeys;
import com.lxq.cloud.module.resume.repository.CandidateRepository;
import com.lxq.cloud.module.resume.service.EmailService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 节点13：淘汰通知。按淘汰原因选择邮件模板发送（年龄不符使用专用模板）。
 */
@Component
@RequiredArgsConstructor
public class RejectNode implements NodeAction {

    private final CandidateRepository candidateRepository;
    private final EmailService emailService;

    @Override
    public Map<String, Object> apply(OverAllState state) {
        Long candidateId = state.value(FlowKeys.CANDIDATE_ID, 0L).longValue();
        String reason = state.value(FlowKeys.REJECT_REASON, "综合评估未通过");
        Candidate c = candidateRepository.findById(candidateId)
                .orElseThrow(() -> new IllegalStateException("候选人不存在: " + candidateId));

        // 年龄原因使用专用模板
        String template = reason.contains("年龄") ? "reject-age" : "reject-general";
        boolean sent = emailService.sendTemplateMail(template, c.getEmail(), Map.of(
                "name", c.getName(),
                "position", c.getTargetPosition() == null ? "应聘岗位" : c.getTargetPosition(),
                "reason", reason
        ), null);

        Map<String, Object> map = new HashMap<>();
        map.put(FlowKeys.NODE_DETAIL, "淘汰通知" + (sent ? "已发送" : "发送失败（详见服务端日志）") + "，原因：" + reason);
        map.put(FlowKeys.LOGS, List.of("[淘汰通知] 原因=" + reason));
        return map;
    }
}
